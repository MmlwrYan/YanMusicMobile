# v0.8.0-alpha.3 验证记录（2027-01-01）

> 范围：在 v0.8.0-alpha.2 基础上开始 **UI 逐页对照桌面端** 的第一轮：修复两处明确偏差
> （首页问候、探索发现页签），并产出逐页对照记录 `docs/UI-COMPARISON-v0.8.md`。
> **对照尚未整体通过**，未覆盖与未实现项见第 4 节。
>
> GitHub Release：[v0.8.0-alpha.3](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.3)（Release ID `506269962`，prerelease；APK 资产 digest `sha256:e6b8ec749a7796403a080b29dc8208ebe66634c6b1a68bc48db5cccac0250be4`）

## 1. 本轮变更

1. **首页问候对齐桌面**：`HomeScreen` 新增 `nickname` 参数，`MusicApp` 传入
   `authState.session?.nickname`；登录后显示 `Hi, {昵称} {时段问候}`（桌面 `Home.vue` 同文案），
   匿名时保持时段问候。`Screens.kt` 其余布局未改动。
2. **探索发现页签对齐桌面**：`MusicApp.kt` 新增 `YanSegmentedTabs`（整条圆角容器、等宽分段、
   选中项白底主色加粗、暗色选中为 elevated），`ExploreScreen.kt` 的 `ExploreTabRow` 由 5 个
   独立 `YanChip` 改为调用该组件；分类筛选仍为横向胶囊。
3. **UI 对照记录**：`docs/UI-COMPARISON-v0.8.md`，参考桌面端 `YanMusic-main/screenshots/*.png`，
   记录侧边栏、为您推荐、探索发现、搜索、我的、我的乐库各子页、设置与外观的逐项判定；
   归档 11 张移动端实机截图 `docs/screenshots/v0.8-ui-*.png`。

## 2. 构建与单测

| 项 | 结果 | 证据 |
|---|---|---|
| 单元测试 | 185 例通过，0 失败 | `:app:testDebugUnitTest` |
| Release lint | 通过 | `:app:lintVitalRelease` |
| Release 构建 | 通过 | `:app:assembleRelease` |
| 版本 | `0.8.0-alpha.3` / `versionCode = 10` | `dumpsys package com.yanmusic.mobile` |
| 签名证书 | 不变，SHA-256 `c4f751fe1ae63b0e9e9feca92aa3dcd67e14b3a4a56467538a20e9ebbe461d3a` | `apksigner verify --print-certs` |
| 16KB 对齐 | 通过 | `zipalign -c -P 16 4` |
| APK | `artifacts/YanMusicMobile-v0.8.0-alpha.3.apk`，12,762,642 字节，SHA-256 `e6b8ec749a7796403a080b29dc8208ebe66634c6b1a68bc48db5cccac0250be4` | `sha256sum -c` |

构建命令（离线，发布包不带微信凭据）：

```
env -u WECHAT_APP_ID -u WECHAT_RELAY_URL bash build-release.sh
# 即 ./gradlew.bat :app:testDebugUnitTest :app:lintVitalRelease :app:assembleRelease --offline --console=plain --no-daemon
```

## 3. WSA 验证（Android 13 / API 33，1920×1080）

| 场景 | 结果 | 证据 |
|---|---|---|
| alpha.2 → alpha.3 覆盖安装 | 成功，登录态与播放队列保留（“我的”仍为已登录，底部播放条保留《晴天》） | `dumpsys package` 版本 `0.8.0-alpha.3`/10；`artifacts/wsa/alpha3.png` |
| 首页问候 | 显示 `Hi, 没摩拉勿扰 下午好` 与 `由此开启好心情 ~` | `docs/screenshots/v0.8-ui-home.png` |
| 探索发现页签 | 分段条 5 项（歌单/排行榜/新碟上架/新歌速递/歌手），选中项白底主色字，真实歌单数据加载 | `docs/screenshots/v0.8-ui-explore.png` |
| 搜索页 | 搜索框 + 热门搜索 + 说明卡正常渲染 | `docs/screenshots/v0.8-ui-search.png` |
| 我的页 | 昵称、畅听/概念徽标、每日权益、已购入口正常 | `docs/screenshots/v0.8-ui-profile.png` |
| 我的乐库枢纽 | 7 项入口、计数/说明正常 | `docs/screenshots/v0.8-ui-library.png` |
| 私人 FM | 红心/小众/速览、口味/风格/探索、大封面卡、喜欢/播放、推荐预览，真实上游 | `docs/screenshots/v0.8-ui-fm.png` |
| 一起听 | 发现/我的房间、筛选、房间号加入、创建房间、真实房间列表（鱼浪、自习中） | `docs/screenshots/v0.8-ui-together.png` |
| 我的云盘 / 已购音乐 / 播放历史 / 听歌档案 | 页面正常渲染并已截图（逐项比对未完成） | `v0.8-ui-cloud.png`、`v0.8-ui-purchased.png`、`v0.8-ui-history.png`、`v0.8-ui-journal.png` |

本轮未执行播放/写操作/登录切换等交互，也未重新截图登录页；相关结论沿用 alpha.2 记录。

## 4. 未完成 / 未验证

- **对照未通过项**：搜索分类页签（单曲/歌单/专辑/歌手/歌词/MV）、登录后首页主区“推荐歌单”
  （当前仍为“免费可播”）、独立设置页与侧栏账号/齿轮入口、个人中心账号档案卡与统计项、
  侧栏歌单区（自建/收藏歌单）、云盘/已购/历史/听歌档案与桌面同位置逐项比对。
- **竖屏/实体机**：未验证；本轮截图均为 WSA 横屏。
- **继承 alpha.2 未完成项**：微信授权/openplat 真实登录（需用户提供移动应用 AppID/AppSecret、
  部署中转并在实体安卓手机验证）、短信验证码/账号密码登录真实上游、写操作真实账号验证、
  v0.7.0 退出门余项（>120s 长离线、真实网络切换、实机存储写满、后台/息屏/Activity 重建、
  完整自动跳过链路）。
