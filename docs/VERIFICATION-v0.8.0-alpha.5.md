# v0.8.0-alpha.5 验证记录（2027-01-01）

> 范围：在 v0.8.0-alpha.4 基础上把播放页对齐桌面端——歌词改为连续逐字染色（Color Wiping）并按桌面比例放大字号/行距，
> 补齐播放倍速 / 音质 / 音效与均衡器，进度条与全部图标搬用桌面同款（Tabler 线性图标 + 桌面 Slider 样式），
> 修复 SQ 角标被裁剪显示不全与均衡器挂载失败。
> **正式版前置任务尚未全部完成**，未完成/受阻项见第 4 节。
>
> GitHub Release：[v0.8.0-alpha.5](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.5)（Release ID `__RELEASE_ID__`，prerelease；APK 资产 digest `sha256:5c4c4328b4455cbb72ce98eb812f4bf6e615d40e4ef0f820f368ca356540b68b`）

## 1. 本轮变更

### 1.1 歌词排版与 Color Wiping

- 桌面参考：`LyricScroller.vue`（`titleFontSize = 1.5rem`、`secondaryFontSize = 1.2rem`、行内边距 16px 8px / 6px 16px、
  当前行 `scale 1 / opacity 1`、其他行 `scale 0.97 / opacity 0.6`、上下 10% 渐隐、当前行居中）、
  `useYrcAnimation.ts`（每字符 span `background-position-x` 100%→0% 按 `progress=(seekMs-start)/(end-start)` 每帧 RAF 更新，
  `LYRIC_LOOKAHEAD = 120ms`，时钟由 `performance.now()` 外推）。
- 移动端（`PlayerScreen.kt`）：
  - 字号：当前行 `30sp`（紧凑布局 24sp 基准）、其他行 `22sp`（紧凑 18sp），副歌词 17/15sp（紧凑 14.5/12.5sp），
    按桌面 `1.5 : 1.2` 比例；行内边距 15dp（紧凑 11dp），水平 20dp。
  - 布局：`LazyColumn` + 半屏 `contentPadding` + `animateScrollToItem(active, scrollOffset = rowHeight/2)` 当前行居中；
    `graphicsLayer { compositingStrategy = Offscreen }` + `drawWithContent { drawRect(Brush.verticalGradient(0f Transparent, 0.14f Black, 0.86f Black, 1f Transparent), BlendMode.DstIn) }` 上下渐隐；
    行切换 `animateFloatAsState`（alpha 0.6↔1、scale 0.97↔1）、`animateColorAsState`。
  - 逐字：`KaraokeLyricLine` 用 `TextMeasurer.measure` + `TextLayoutResult.getBoundingBox` 记录每个字符的起止时间与水平范围
    （`LyricCharWindow`），未播色整行绘制一次，再用 `clipRect(right = 最远已播字符边界)` 叠绘已播色；最远已播字符按其 `progress`
    在 `left..right` 间连续推进，实现从左向右擦除式染色；每帧至多两次 `drawText`。当前行才使用逐字结构，非当前行与副歌词/翻译仍为普通 `Text`。
  - 时钟：`LyricPlaybackClock` 以 250ms 播放器 tick 为锚点，`withFrameNanos` 按 `playbackRate` 外推位置；漂移超过 350ms 重锚；
    暂停时直接取 `positionMs`。
  - 交互：点击歌词行调用 `PlaybackManager.seekToMs(ms)` 跳转并播放。

### 1.2 播放倍速 / 音质 / 音效与均衡器

- 模型（`AudioEffects.kt`）：
  - `PlaybackRateSettings`：`MIN 0.1 / MAX 5.0 / DEFAULT 1.0`，预设 `[0.5, 0.75, 1.0, 1.25, 1.5, 2.0, 3.0]`，
    `normalize` 保留两位小数（容纳 0.75/1.25），`display` 整数显示 `1.0x`、否则去尾零（`0.75x`、`1.25x`、`0.7x`），
    `toSlider = round(rate*10)`、`fromSlider = normalize(round(v)/10)`。
  - `AudioQuality`：`STANDARD 标准 128 SD` / `HIGH 高品质 320 HQ` / `LOSSLESS 无损 flac SQ` / `HIRES Hi-Res HR` / `SUPER 臻品音质 super DSD`。
  - `AudioEffect`：11 项（原声 / 钢琴 / 人声 / 伴奏 / 重低音 / 古风 / 唢呐 / DJ / 蝰蛇母带 / 蝰蛇全景声 / 蝰蛇超清），
    `requestQuality`：人声/伴奏 → `acappella`，其余音效 → `magic_<apiValue>`，蝰蛇原样。
  - `EqualizerSettings`：10 段 `[60, 170, 310, 600, 1000, 3000, 6000, 12000, 14000, 16000]` Hz，-12..12 dB，0.1 步进，
    8 预设（默认/流行/摇滚/古典/爵士/电子/重金属/民谣），`computeHeadroomGainDb`、`buildFilterChain`、`encode/decode`。
  - `AudioResolution`：解析 `relate_goods`、`matchesQuality` / `hasQuality` / `availableQualities` / `fallbackQualities` / `candidatesFor`。
- 取链（`KugouClient.qualityCandidates`）：先按 `relate_goods` 匹配候选，再追加回退链
  （SUPER/HIRES/LOSSLESS → lossless flac → high 320 → hash 128；HIGH → 320 → 128；STANDARD → 128），按 `hash to quality` 去重；
  `parseSongUrlResult` 标签：`flac`→无损、`320`→高品质、`high`→Hi-Res、`super`→臻品、`acappella`→人声/伴奏、`magic_*`→音效、`viper_*`→蝰蛇音效、否则标准。
- 引擎（`PlatformAudioEngine.kt`）：倍速用 `PlaybackParams.setSpeed/setPitch`；均衡器用 `DynamicsProcessing`（API 28+）10 段 pre-EQ，
  应用前按 `computeHeadroomGainDb` 统一衰减防削波；`PlaybackManager` 中均衡器应用 60ms 防抖。
- 交互（`PlayerScreen.kt`）：倍速/音质/音效三弹层，切换后 `PlaybackManager.setAudioQuality/setAudioEffect` 重载当前曲并保持位置与播放态；
  设置页（“我的”页“播放与外观”卡）移除“音质偏好”行，音质只在播放页选择。

### 1.3 进度条、图标与角标

- 新建 `TablerIcons.kt`：按桌面 `icons.ts` 原始 SVG body 构建 26 个 `ImageVector`（stroke 2、round cap/join、viewBox 24）：
  `ChevronDown / DotsVertical / Dots / Playlist / MusicPlus / Heart / HeartFilled / Music / MusicOff / AlertTriangle / Repeat / RepeatOnce / Shuffle / Gauge / Adjustments / List / PlayerSkipBack / PlayerSkipForward / Play / Pause / X / Check / Trash`，
  以及桌面 `AudioWaveIcon.vue` 的 26×26 实心声波 `AudioWave`。
- 播放页（`PlayerScreen.kt`）：
  - 进度条 `YanPlayerProgressSlider`：`Slider` 自定义 track/thumb——轨道高 3dp、`white 18%`、主色已播段；
    滑块 10dp 白色圆形 + `1dp black 14%` 描边 + 2dp 投影，拖动放大 1.25（`tween 200ms`，减少动画时 0）；两侧 10sp Medium 等宽时间（宽 38dp）。
  - 传输按钮：模式 22dp（`white 50%`）、上一首/下一首 22dp（`white 70%`）、播放圆按钮 38dp（宽屏 44dp）`white 15%` 底 + `white 20%` 描边，
    播放图标 16dp 右偏 1dp 居中补偿、暂停 20dp、缓冲转圈；按压缩放 0.90。
  - 功能按钮：倍速 `Gauge`、音质 `AudioWave`、音效 `Adjustments`、队列 `List`，图标 20dp，默认 `white 50%`、激活纯白。
  - 角标：外层 42dp 容器不裁剪 + 内层 38dp 圆形按压区；角标 `TopEnd`、`offset(x = 2dp, y = -2dp)`、高 15dp、最小宽 16dp、圆角 50%、
    `white 92%` 底、`9sp` 粗体 `#111111` 文字（桌面 `.lyric-bar .badge` 同款）；显示 `SD/HQ/SQ/HR/DSD`、`FX/EQ`、倍速。
  - 顶栏/弹层/队列图标同步替换（`ChevronDown`、`DotsVertical`、`Heart/HeartFilled`、`Check`、`X`、`Trash` 等）。
- 迷你播放条（`MusicApp.kt`）：进度条 3dp、已播段改纯主色；播放/暂停/下一首换 `Pause 20dp` / `Play 17dp 右偏` / `PlayerSkipForward 24dp`；
  歌曲行当前播放指示 `Adjustments 15dp`；歌曲卡更多 `Dots 17dp`、播放按钮 `Pause 16dp` / `Play 15dp`；操作弹窗 `MusicPlus / List / Heart`。

### 1.4 均衡器挂载修复

- 现象：WSA 运行时日志 `YanPlatformEngine: DynamicsProcessing unavailable: IllegalArgumentException PreEqBandCount changed from 0 to 10`，均衡器完全不生效。
- 根因：`DynamicsProcessing.Config.Builder(variant, channelCount, preEqInUse, preEqBandCount, mbcInUse, mbcBandCount, postEqInUse, postEqBandCount, limiterInUse)`
  原传 `preEqInUse = false` 同时 `preEqBandCount = 10`，框架校验认为频段数从 0 变为 10 抛异常。
- 修复：改为 `preEqInUse = true, preEqBandCount = 10`，其余处理块 `mbc/postEq/limiter` 均为 `false, 0`；
  并在 `onPreparedListener` 中 `if (dynamics == null) attachDynamics(ready)` 重试挂载。
- 验证：`YanPlatformEngine: DynamicsProcessing attached session=153 bands=10`；均衡器弹层不再出现“当前设备不支持系统均衡器”提示。

## 2. 构建与单测

| 项 | 结果 |
|---|---|
| 单元测试 | 198 例通过，0 失败（新增 `AudioEffectsTest` 9 例） |
| `lintVitalRelease` / `assembleRelease` | 通过 |
| 版本 | `0.8.0-alpha.5` / `versionCode = 12` |
| 签名 | 证书 SHA-256 `c4f751fe…1d3a`（不变） |
| 16KB 对齐 | `zipalign -c -P 16 4` 通过 |
| APK | `artifacts/YanMusicMobile-v0.8.0-alpha.5.apk`，12,844,558 字节，SHA-256 `5c4c4328b4455cbb72ce98eb812f4bf6e615d40e4ef0f820f368ca356540b68b` |

`AudioEffectsTest` 覆盖：倍速归一化/显示/滑杆（含 0.75/1.25 两位小数）、均衡器预设与归一化、编码往返与回退补零、
headroom（平直 0、仅衰减 0、单段 +6dB ≈ -6dB、全段 +12dB 在 -40..-11.5 之间、摇滚在 (-12, 0)）、filter chain
（`volume=-…dB` + 8 个 `equalizer=f=…:g=…:w=1`）、`AudioEffect.requestQuality`、`relate_goods` 解析与匹配/候选、
`fallbackQualities`、带 goods 时的完整候选顺序。`KugouProtocolTest` 中“高品质”标签断言同步更新。

## 3. WSA 验证（Android 13 / API 33，1920×1080，覆盖安装保留登录态）

- **歌词 Color Wiping**：播放《晴天》/《发如雪》时当前行左侧已播色与中间字符部分染色、右侧未播色同屏可见
  （如“我好想再淋一遍”第 1 字已播色、第 2 字部分染色；“我等待苍老了谁”前两字已播色、其余白色）；字号明显放大、当前行居中、上下渐隐。
- **倍速**：打开弹层（滑杆 0.1–5.0 + 7 预设 + 当前值），选 `0.75x` 后按钮显示 `0.75x` 徽标、弹层值显示 `0.75x`、预设高亮。
- **音质**：弹层 5 档（标准/高品质/无损/Hi-Res/臻品音质）带 `SD/HQ/SQ/HR/DSD` 徽标与勾选；选“高品质”后日志
  `load start title=晴天 quality=HIGH effect=none`、`resolved … label=高品质 · 320 kbps`，标签更新为“高品质 · 320 kbps”，进度保持。
- **音效**：三页签（音效/均衡器/空间音效）；选“钢琴”后日志 `load start title=发如雪 quality=HIGH effect=piano`、
  `resolved … label=标准 · 192 kbps · 音效:钢琴 · 试听片段`，按钮显示 `FX` 徽标，标签如实显示“试听片段”。
- **均衡器**：10 段竖滑杆 + 8 预设；选“摇滚”后滑杆呈摇滚曲线、按钮显示 `EQ` 徽标、出现“重置”；
  日志 `DynamicsProcessing attached session=153 bands=10`，无“不支持系统均衡器”提示。
- **空间音效**：显示“暂无音效文件”。
- **角标**：`SQ`、`0.75x`、`HQ`、`EQ`、`FX` 白底黑字胶囊完整显示，不再被圆形裁剪；截图核对 `0.75x`/`HQ`/`EQ` 三枚角标。
- **“我的”页**：已无“音质偏好”行（“播放与引擎”分区仅实时状态与停止播放并释放引擎）。
- **截图**（`docs/screenshots/`）：`v0.8-ui-player-alpha5.png`（播放中，Color Wiping + 进度条/图标/徽标）、
  `v0.8-ui-player-lyrics-alpha5.png`（歌词区近景）、`v0.8-ui-player-speed-alpha5.png`、`v0.8-ui-player-quality-alpha5.png`、
  `v0.8-ui-player-effect-alpha5.png`、`v0.8-ui-player-eq-alpha5.png`、`v0.8-ui-player-spatial-alpha5.png`、`v0.8-ui-home-miniplayer-alpha5.png`。
- 说明：一次 WSA 截屏出现底部控制区整行彩色条纹（y≈910–917），重截同一界面后消失且像素扫描无异常，判断为 WSA `screencap` 偶发花屏，非应用渲染问题。

## 4. 未完成 / 受阻（正式版前置）

1. **需外部条件**：
   - 微信授权/登录真机验证：需移动应用 AppID/AppSecret、部署 `tools/wechat-relay/`、
     注入 `WECHAT_APP_ID`/`WECHAT_RELAY_URL` 重打包，并在已安装微信的实体安卓手机验收。
   - 短信验证码/账号密码登录真实上游：需真实手机号/密码。
   - 实体机与竖屏验证。
2. **待实现/待对齐**：
   - 搜索分类页签（单曲/歌单/专辑/歌手/歌词/MV）及对应结果页。
   - 登录后首页主区“推荐歌单”（当前仍为“免费可播”）。
   - 独立设置页与侧栏账号/齿轮入口。
   - 侧栏歌单区（自建/收藏歌单）。
   - 播放页：空间音效（IR 文件）、副歌词（翻译/音译）逐字染色、进度条高潮刻度、音量按钮、分享/桌面歌词按钮。
   - 云盘/已购/历史/听歌档案与桌面同位置的逐项截图比对。
3. **v0.7.0 退出门余项**：>120s 长离线不自动出声、真实 Wi‑Fi/蜂窝切换、实机存储写满、
   后台/息屏/Activity 重建、完整连续 3 首自动跳过与队尾停止。
4. 本轮未在实体手机验证竖屏紧凑布局（`compactLyricHeight` / 紧凑字号与行距）与系统均衡器以外的蓝牙/耳机输出场景。
