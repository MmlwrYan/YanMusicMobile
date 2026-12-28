# YanMusicMobile

YanMusic 的 Android 原生移动端。当前发布 **v0.2.0 预览版**：在线内容只接酷狗单音源，先把“搜到真实歌曲 → 播出声音 → 连续播放 → 锁屏后台可控”这条链路做完整；不包含多音源、插件和离线音频库。

> 版本规划与后续门槛见 [v0.x 路线图](docs/ROADMAP.md)；最新 WSA 真实验证记录见 [v0.2.0 验证记录](docs/VERIFICATION-v0.2.0.md)（上一版见 [v0.1.0 验证记录](docs/VERIFICATION-v0.1.0.md)）。

![平板横屏首页](docs/screenshots/tablet-home.png)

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

- **未做酷狗账号登录、扫码/短信验证、会员与试听权益映射**。目前只保证“此刻匿名取链能成功”的曲目可播；VIP/地区受限曲目会如实失败，不会绕过权益，也不会换源。
- 登录、账号礼包和完整音质矩阵属于后续 **v0.4.0**；本轮没有用假登录入口占位。
- 仅在 **WSA 2407（Android 13 / API 33，x86_64）** 真机环境中验证；没有在实体 Android 手机、平板、蓝牙耳机或真实来电场景上跑完硬件矩阵。手机竖屏布局通过调试专用的 412dp 窄屏预览验证，见“验证”一节。
- 通知栏按钮由系统媒体样式承载，实体/蓝牙媒体按键已实测；通知栏按钮的直接点击、真实耳机拔出广播、系统来电抢占尚未在硬件上逐项验收。
- 本地导入文件选择器需要人工操作，本轮只验证了代码路径能编译，未在 WSA 完成导入后的出声验收。
- 尚未实现 Room/DataStore 数据库迁移体系（当前用 SharedPreferences 保存小型 JSON 快照）；目前只验证了 v0.1.0 → v0.2.0 的覆盖升级，多版本迁移链在 v0.5.0 / v0.9.0 继续。
- 没有下载/离线音频缓存、插件、多音源、桌面端歌单同步、评论/MV、音效/EQ。

## 播放引擎调整（重要）

原路线图以 Rust/JNI/libmpv 作为唯一播放内核。v0.1.0 在 WSA 上真实测试时发现：

1. arm64 libmpv 在 ARM 翻译层能创建引擎，首次加载还会因缺少 `libc++_shared.so` 失败；补齐与 libmpv 构建匹配的 NDK 30 `libc++_shared.so` 后，`ao=aaudio` 会发生原生 `SIGSEGV`，`ao=audiotrack` 加载后立即 EOF，`ao=opensles` 报配置错误，只有 `ao=null` 能解码。
2. 同一 APK 改用 Android 系统 `MediaPlayer` 后，在 WSA 上真实出声、进度推进、MediaSession 为 `STATE_PLAYING`，后台与媒体按键均工作。

因此 **v0.1.0 的在线播放关键路径改用 Android 系统 `MediaPlayer`**（`PlatformAudioEngine`），后台服务、通知、MediaSession、队列和界面不变。`yan-engine-*` 与 libmpv 构建脚本仍保留为实验实现，但不进入发布 APK，也不再是正常播放的前置条件。该调整已记录在路线图与验证文档中；正式版前是否恢复 libmpv 需要基于真实手机硬件的 AudioTrack/AAudio 结果另行决定。

## 技术结构

| 层 | 实现 |
|---|---|
| UI | Kotlin + Jetpack Compose Material3；`MusicApp.kt`、`Screens.kt`、`PlayerScreen.kt`、`CoverArt.kt` |
| 页面状态 | `CatalogViewModel` 负责首页榜单、免费可播筛选与搜索分页 |
| 播放权威 | `PlaybackManager`：队列、模式、取链、自动续播、失败重试、歌词、收藏/最近播放持久化 |
| 播放引擎 | `PlatformAudioEngine`：Android `MediaPlayer`，`prepareAsync` + 进度轮询 |
| 后台 | `PlaybackService`：前台服务、通知、MediaSession、音频焦点、becoming-noisy 广播 |
| 在线数据 | `KugouClient`：搜索、榜单、CDN 取链（签名 key = MD5(hash + `kgcloudv2`)）、歌词；直连酷狗，不内嵌 Node、不自建中转 |
| 数据保存 | `LibraryStore`：SharedPreferences 中的 JSON 快照，只存曲目身份/展示信息，不存播放地址 |
| 主题 | `Theme.kt`：桌面端色板 + 封面提取的主题色归一化；`CoverArt.kt` 负责封面缓存、取色和沉浸背景 |
| 实验实现 | `yan-engine-core` / `yan-engine-jni` / `MpvEngine.kt`，不随 v0.2.0 APK 发布 |

### 网络与合规说明

- 搜索/榜单域名 `mobilecdn.kugou.com` 的 TLS 证书不匹配该主机名，取链接口返回的音频 CDN 地址本身也是 HTTP，所以 `network_security_config.xml` **仅对 `*.kugou.com` 放行明文流量**；其他域名保持禁止明文。应用不保存或复用任何用户凭据。
- `KugouClient` 取链使用酷狗 CDN 接口（`trackercdn.kugou.com/i/v2`），不绕过付费检查；不可播时显示原因。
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

- 产物：[artifacts/YanMusicMobile-v0.2.0.apk](artifacts/YanMusicMobile-v0.2.0.apk)（11,283,055 字节，通用 ABI，仅含 AndroidX 自带的 `libandroidx.graphics.path.so`）
- 校验：[artifacts/YanMusicMobile-v0.2.0.apk.sha256](artifacts/YanMusicMobile-v0.2.0.apk.sha256) · `b4c40994de300bdd450da7354f3e5f1d87338f810e1a0d35f58814f936cc78c`
- `applicationId = com.yanmusic.mobile`，`versionCode = 2`，`versionName = 0.2.0`，第一次发布后不再更改标识。
- 旧的 `v0.0.1-alpha` 和 `.demo` 技术预发布不继承升级链，需卸载旧包后安装本版。

## 已验证环境与验证摘要

- WSA `2407.40000.4.0`，Android 13 / API 33，x86_64；宿主窗口 1602×939 横屏。
- v0.1.0 已验证：首页/搜索/播放/暂停继续/切歌/进度推进/MediaSession/通知与前台服务/后台继续播放/媒体按键/杀进程后恢复队列并暂停；v0.2.0 新增验证公开歌单与详情、下一首播放/追加队列/清空、预解析命中、随机历史上一首、v0.1.0→v0.2.0 覆盖升级。
- 表格式、逐项证据和命令见 [docs/VERIFICATION-v0.2.0.md](docs/VERIFICATION-v0.2.0.md) 与 [docs/VERIFICATION-v0.1.0.md](docs/VERIFICATION-v0.1.0.md)。
- 单元测试 21 例通过：`KugouClientTest` 7 例 + 既有引擎/参数测试 14 例。

## 文档

- [v0.x 路线图](docs/ROADMAP.md)（含 v0.1.0/v0.2.0 实际实施状态与引擎偏差说明）
- [v0.2.0 验证记录](docs/VERIFICATION-v0.2.0.md)
- [v0.1.0 验证记录](docs/VERIFICATION-v0.1.0.md)
- [变更记录](CHANGELOG.md)

## 许可

**GPL-3.0-or-later**，与上游 YanMusic 保持一致。第三方接口参考桌面端的 KuGouMusicApi（MIT）；本仓库不内置该 Node 服务。
