# v0.8.0-alpha.4 验证记录（2027-01-01）

> 范围：在 v0.8.0-alpha.3 基础上修复账号卡片“色差矩形”观感问题、建立并铺开与桌面端
> 对齐的动效体系、个人中心补齐统计行与账号档案卡。
> **正式版前置任务尚未全部完成**，未完成/受阻项见第 4 节。
>
> GitHub Release：[v0.8.0-alpha.4](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.4)（prerelease；APK 资产 digest `sha256:dd4f4aa5b89781a839b13cddfd4c77108d75bd7835a464edd6f3d6053da98814`）

## 1. 本轮变更

### 1.1 账号卡片与阴影卡片背景

- 现象：账号卡片内文字区域看起来套着一个颜色略浅/略深的矩形，卡片边缘有一圈与卡片底色不同的色带。
- 根因：`Modifier.shadow(...)` 画在卡片背景下方，而背景使用带 alpha 的颜色
  （`card.copy(alpha = 0.92~0.97)` 或 `accent 0.24 / card 0.94 / secondary 0.16` 渐变），
  阴影从半透明背景透出，在靠近边缘处形成更深的色带。
- 修复：新增 `yanTintedCardBrush(palette)`（主色 10% / 卡片底 / 次色 6% 的不透明混合渐变），
  普通卡片背景改为不透明 `palette.card`。涉及：`ProfileHeroCard`、`PlaylistHeroCard`、
  `YanSongCard`、`YanFeatureCard`、搜索框、侧栏导航条、底部迷你播放条、发现页歌单卡、
  我的乐库卡。

### 1.2 动效体系（`YanMotion.kt`）

| Token | 值 | 桌面来源 |
|---|---|---|
| 页面切换 | 450ms `ease-out`，淡入 + 上移 6dp | `--page-transition-duration: 0.45s`、`enter-y: 6px` |
| 换色（主题/选中） | 300ms | `transition-colors duration-300` |
| 按压回弹 | 160ms，按钮 0.92 / 卡片 0.97 / 行 0.985 | `active:scale-90`、`transition: all 0.2s ease` |
| 列表错峰入场 | 450ms，35ms 步进，最多 8 项 | 页面进入动画 |
| 封面过渡 | 220ms 交叉淡入 | 封面切换过渡 |

- 所有时长在 `LocalReduceMotion`（系统“减少动画”）为真时归零。
- 应用位置：`MusicApp` 主页面切换（`Crossfade` → `AnimatedContent`）、侧栏导航项、底部导航条
  （`YanNavRail`）、`YanPillButton`、`YanSegmentedTabs`、`YanChip`、`YanSongRow`、`YanSongCard`
  （含网格错峰）、`YanFeatureCard`、`MeActionRow`、VIP 权益行、`CoverArt`。

### 1.3 个人中心统计与账号档案

- `KugouProfile` 新增 `level/follows/fans/visitors/gender/rtime/listenMinutes/province/city/signature`，
  由现有 `/v3/get_my_info` 响应解析（`p_grade/follows/fans/hvisitors/gender/rtime/duration/province/city/descri`）。
- `AuthUiState.profile` 保存最近一次资料（不落盘；登出/失效清空）。
- 账号卡片新增统计行 `Lv.等级 / 关注 / 粉丝 / 访客`；新增“账号档案”卡（用户 ID / 性别 / 乐龄 /
  累计听歌 / 所在地区），`formatListenAge` 与 `formatListenMinutes` 对齐桌面 `Profile.vue`。

## 2. 构建与单测

| 项 | 结果 |
|---|---|
| 单元测试 | 188 例通过，0 失败（新增 `ProfileArchiveFormatTest` 3 例） |
| `lintVitalRelease` / `assembleRelease` | 通过 |
| 版本 | `0.8.0-alpha.4` / `versionCode = 11` |
| 签名 | 证书 SHA-256 `c4f751fe…1d3a`（不变） |
| 16KB 对齐 | `zipalign -c -P 16 4` 通过 |
| APK | `artifacts/YanMusicMobile-v0.8.0-alpha.4.apk`，12,779,022 字节，SHA-256 `dd4f4aa5b89781a839b13cddfd4c77108d75bd7835a464edd6f3d6053da98814` |

## 3. WSA 验证

- 覆盖安装 alpha.4（保留登录态与队列），版本显示 `0.8.0-alpha.4`。
- “我的”页：账号卡片不再出现色差矩形，背景为均匀的白色微渐变；统计行显示
  `Lv.4 / 关注 3 / 粉丝 3 / 访客 21`；“账号档案”显示用户 ID `2152672181`。
- 截图：`docs/screenshots/v0.8-ui-profile-alpha4.png`。说明：截图时 WSA 外网不可用
  （`ping 114.114.114.114` 100% 丢包），头像与底部封面显示占位底色；不影响卡片/统计/档案验证。
- 动效为代码层实现与编译验证；WSA 截图为静态画面，未录制动画，**未做逐项目视动效验收**。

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
   - 云盘/已购/历史/听歌档案与桌面同位置的逐项截图比对。
3. **v0.7.0 退出门余项**：>120s 长离线不自动出声、真实 Wi‑Fi/蜂窝切换、实机存储写满、
   后台/息屏/Activity 重建、完整连续 3 首自动跳过与队尾停止。
4. 本轮 WSA 外网不可用，未重跑真实账号上游链路；沿用 alpha.2/alpha.3 结果。
