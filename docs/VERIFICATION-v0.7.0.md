# v0.7.0 验证记录（弱网与可诊断）

> 日期：2026-12-31（计划 2026-12-30，交付晚 1 天）  
> 分支：`android-native`  
> 测试包：`com.yanmusic.mobile`，`versionCode = 7`，`versionName = 0.7.0`  
> 环境：WSA `2407.40000.4.0`，Android 13 / API 33，x86_64；物理 1920×1080 / 200dpi；应用窗口 1600×900px（约 1280×720dp）
> GitHub Release：[v0.7.0](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.7.0)（Release ID `505371047`，prerelease；APK 资产 digest `sha256:e8eea4ab7d46696e865108d16ff05d4415f40a8b68c8f5e953ad9a84699d9230`）

## 结论

v0.7 的统一错误分类、单曲有限重试与退避、不可重试错误的单次终态、可取消的高延迟请求、
CDN 中断后的新地址重取、诊断页与系统文件选择器脱敏导出、v0.6.0→v0.7.0 升级均已走通。
诊断导出和 release 清单也确认不含凭据/签名 URL 查询参数，debug 接收器不在 release 包。
79 项单元测试和 `lintVitalRelease` 通过，签名 release 包可安装并覆盖 v0.6.0。

**本版本尚未完全通过路线图退出门**，以下项目不计作通过：

- 连续 3 首自动跳过并在第 4 首停止/队尾不回绕的完整 WSA 链路没有跑完：宿主窗口失焦
  导致音频焦点丢失、重试被暂停（见 §4）。单曲重试上限和自动续播已分别验证，跳过上限
  目前只有策略常量单测与代码路径，不是完整真机结论。
- 离线超过 120s 后保持暂停、不自动出声：只有阈值策略单测；WSA 只实测了 8s 离线自动
  恢复。
- 60 分钟、至少 20 首的稳定网络连续播放未完成；切后台/息屏/Activity 重建也没有在
  v0.7 重新跑完整矩阵。WSA 在无可见窗口时会停止媒体播放（Microsoft/WSA#462），测试
  期间宿主窗口也多次失焦；v0.3 的旧构建有 32 分钟息屏记录，但不能代替 v0.7 的结论。
- 真实 Wi‑Fi/蜂窝切换、实机存储写满没有在 v0.7 的 WSA 上实测；WSA 无蜂窝，存储写满
  仍只有模拟 `SQLiteFullException` 的单测。
- 只验证 WSA 虚拟设备的 1280×720dp 窗口；没有实体手机/平板，也未在 v0.7 重跑 412dp
  窄屏和紧凑横屏故障 UI。

## 1. 测试与构建

| 检查 | 结果 | 证据 |
|---|---|---|
| 单元测试 | 79 例通过，0 失败 | Gradle `:app:testDebugUnitTest`；12 个测试类文件 |
| 新增策略测试 | `PlaybackErrorsTest` 11 例 | 错误分类、酷狗业务码、HTTP/CDN 分离、MediaPlayer 码、退避/抖动、离线阈值、预取冷却、重试/跳过常量 |
| 新增诊断测试 | `DiagnosticsTest` 7 例 | URL/content URI 脱敏、敏感键值、控制字符/截断、120 条环、条目标题脱敏、本地/在线曲目身份、JSON 字段 |
| 既有测试 | 61 例保持通过 | v0.6 及之前 |
| Release lint | 通过 | `:app:lintVitalRelease` |
| 签名 | 通过，证书与 v0.6 相同 | `apksigner verify --print-certs`，SHA-256 `c4f751fe1ae63b0e9e9feca92aa3dcd67e14b3a4a56467538a20e9ebbe461d3a` |
| 16KB 对齐 | 通过 | `zipalign -c -P 16 4`，exit 0 |
| 版本 | `versionCode=7` / `versionName=0.7.0` | `aapt2 dump badging` / `dumpsys package` |
| 原生 ABI | `arm64-v8a`、`armeabi-v7a`、`x86`、`x86_64` | `aapt2 dump badging`（仍不含 libmpv/Rust） |
| Debug 钩子 | release 清单 0 个 `DebugFaultReceiver`/`DEBUG_FAULTS` | `aapt2 dump xmltree --file AndroidManifest.xml` 对 release APK 扫描 |
| 发布包 | 11,952,022 字节 | SHA-256 `e8eea4ab7d46696e865108d16ff05d4415f40a8b68c8f5e953ad9a84699d9230` |

## 2. 错误分类与重试

Debug 构建用 `debug_resolve_fault` 在解析边界注入；这些失败是**模拟的上游失败**，不是
自然出现的线上故障。Release 包不包含该入口。

| 注入 | 预期 | 实际 | 结论 |
|---|---|---|---|
| `timeout:2` | 前 2 次失败，第 3 次成功 | 日志 19:46:51.835 失败 → 52.681 重试（约 0.85s）→ 52.682 失败 → 54.326 重试（约 1.64s）→ 54.498 resolved、54.700 playing；随后 MediaSession `PLAYING` | 通过 |
| `timeout:20`（持续） | 每曲最多再试 2 次，之后明确终态，不无限重试 | 19:47:21.050、22.146、24.079 共 3 次 load start，之后无请求；界面“连接超时 / 下一步：网络较慢或服务无响应，请稍后重试 / 本曲已重试 2/2 次”，MediaSession 无 active state | 通过（单曲终态） |
| `timeout:3` 后点击“重试播放” | 手动重试重置预算、重新取链；按钮可见可点 | 修复布局后按钮 bounds 可见；点击后 19:48:52.348 新 load start → 52.521 resolved → 52.669 playing，MediaSession `PLAYING` | 通过 |
| `rights:1` | 一次失败、不自动重试；显示权益不足 + 下一步 | 1 次 load start/failure `RIGHTS`（upstream=35104），界面“权益不足 / 当前账号没有这首歌的播放权益，可切换其他曲目” | 通过 |
| `missing:1` | 响应缺字段 → 上游协议异常，不自动重试 | 1 次 `UPSTREAM_PROTOCOL`（upstream=20010）；提示“酷狗接口可能已变更或返回缺字段，请稍后重试或检查更新” | 通过 |
| `http403:1`（网关 403） | 上游协议异常，不自动重试 | 1 次 `UPSTREAM_PROTOCOL` http=403 | 通过 |
| `region:1` | 地区受限，不自动重试 | 1 次 `REGION`；提示“当前地区暂不支持播放这首歌” | 通过 |
| `auth:1` | 登录失效，不自动重试 | 1 次 `AUTH_EXPIRED`；提示“请重新扫码登录” | 通过 |
| `decode:1` | 解码失败，不自动重试 | 1 次 `DECODE`；提示“无法解码这个音频，请尝试其他曲目” | 通过 |
| `debug_cdn_fail_after_ms=5000` | 播放中地址失效只刷新当前曲、新 lease 继续 | 20:42:21.766 `URL_EXPIRED debug_cdn_interrupt`；22.836 新 load start → 22.983 resolved → 23.127 playing；MediaSession `PLAYING` | 通过 |

说明：`rights`/`missing`/`http403`/`region`/`auth`/`decode` 等不可重试路径都只出现一次
`load start` 和一次 `playback failure`；界面给出分类标题、受控说明、下一步动作和“重试
播放”按钮。播放页错误块出现时与进度条/控制区重叠、遮住重试按钮的问题已在调试中发现并
修复：宽屏状态出现时缩小封面并允许左侧信息列滚动（见截图）。

![超时终态、下一步与重试播放](screenshots/v0.7-timeout-terminal.png)

## 3. 网络、离线与请求取消

### 3.1 播放中模拟掉线 8 秒（Debug）

`--el debug_network_drop_after_ms 5000 --el debug_network_down_ms 8000` 启动后，在播放
约 1 秒后依次触发离线/恢复：

- 掉线期间界面：“等待网络恢复 / 网络已断开，正在等待恢复 / 下一步：恢复网络后会尝试
  从此处继续”；MediaSession `state=1`（停止）但保留位置 44.287s；
- 恢复后日志 20:41:06.713 新 load start → 06.755 resolved → 06.837 playing，位置从
  离线点继续；约 4 秒后宿主窗口失焦（`UserInputRedirectionHandler: moveTaskToFront` +
  AudioFocus 放弃），播放被系统暂停。**恢复取链本身通过，后续持续播放不是本条证据**。

![等待网络恢复状态](screenshots/v0.7-offline-wait.png)

### 3.2 长离线与地址刷新（未全部完成）

- `shouldAutoResumeAfterOffline` 单测：`0`、阈值 `120000-1` 返回 true；`120000`、
  10,000,000、`-1` 返回 false。真正注入 >120s 离线并在恢复后检查“保持暂停、不自动出声”
  **未在 WSA 跑完**。
- 地址过期/CDN 拒绝的 `forceFreshLease` 路径在 §2 的 CDN 注入中实测；下一首旧地址
  不得复用由 `invalidatePrefetch()` + `forceFreshLease` 代码路径保证，并有单测覆盖
  `URL_EXPIRED` 的 `forceFreshLease` 标记；未做“让旧地址过期后切到下一首”的自然 WSA 场景。

### 3.3 弱网高延迟与取消

`debug_resolve_delay_ms=3000`、`debug_resolve_delay_count=1`：

- 开始取链后在缓冲中取消（播放页暂停）：日志只有一次 `load start`，没有后续
  `resolved`/`playing`；4 秒后 MediaSession 仍为暂停位置 65.933s，没有迟到结果覆盖；
- 再次点击播放：20:43:27.909 新 load start → 28.111 resolved → 28.227 playing，恢复
  正常。

### 3.4 预取请求上限

v0.7 实现时发现预取失败会在每个 tick 重新发起：已加入同曲每轮最多 3 次、2s/4s/8s 冷却
（封顶 30s），失败不打断当前曲，之后由切歌时的正式解析接管。策略已由
`prefetchFailuresUseBoundedBackoff` 单测覆盖；未单独在 WSA 上给预取失败计时。

## 4. 自动跳过、快速操作与队列

- 正常自动续播：`千与千寻` 自然结束后日志显示下一首 `Theme of Mitsuha` 的 load start/
  playing（20:45:13.567 起），队列未被清空。
- 快速操作：连续 4 次下一首、进度条 seek、两次播放切换后无崩溃/ANR；日志显示中间多次
  load 被新代次取消（未出现相应 playing），最终只有最后一首 `加油特种兵 · 成长` 进入
  playing，MediaSession 只有一个稳定描述。
- **未通过**：用广播在播放中注入 `cdn:20` 并 seek 到曲末后，第 1 首自然结束并自动切到
  `Theme of Mitsuha`，观察到 2 次 `CDN_REJECTED` 失败；随后宿主失焦触发
  `UserInputRedirectionHandler: moveTaskToFront`、MediaPlayer reset 和
  `abandonAudioFocus`，重试被取消，完整“3 首跳过 → 第 4 首终态/队尾不回绕”未跑完。
  该链路的策略常量 `MAX_AUTO_SKIPS=3`、`MAX_RETRIES_PER_TRACK=2` 有单测；WSA 结论只记
  为“部分验证”。

## 5. 诊断页与脱敏导出

诊断入口在“我的 → 诊断与导出”。弹窗显示引擎、音频输出、当前曲目身份、队列/版本、
最近错误分类/重试次数和最近脱敏事件；底部按钮“清空事件”“导出脱敏诊断”，并说明仅本机、
不自动上传、由用户决定是否发出。

![v0.7 诊断与导出（release 升级后）](screenshots/v0.7-diagnostics.png)

### 5.1 Debug 导出

通过系统 `CreateDocument` 选择器保存到 `Download/yanmusic-diagnostics-20261231-194608.json`
（1632 字节）：

- `schemaVersion: 1`，`app.versionName=0.7.0`、`versionCode=7`、`buildType=debug`；
- 引擎 `Android MediaPlayer`、音频输出 `内置扬声器`、音质参数 `平台解码 · MediaPlayer`；
- 当前曲目 `kugou:f031…`、时长 182000ms；队列 8 首、索引 0、模式列表循环；
- `playback.status=paused`、`positionMs=17868`、`retryCount=0`；
- `recentEvents` 2 条：startup、prepared；startup 的 detail 不含凭据。

### 5.2 Release 升级后导出

在 v0.6.0→v0.7.0 覆盖升级后再次导出
`Download/yanmusic-diagnostics-20261231-205829.json`（1329 字节）：

- `buildType=release`，`versionName=0.7.0`、`versionCode=7`；
- `playback.status=idle_with_track`、`positionMs=16684`、`qualityPreference=无损`、
  `queueSize=8`、`currentIndex=0`、`retryCount=0`；
- `currentTrack` 为 `kugou:f0315c676f1fa4837af90a2957081cf0`（hash 是歌曲身份，不是设备
  标识）；`recentEvents` 只有 startup；
- 原始 JSON 扫描：`https?://` 0 处、`content://` 0 处、
  `token|cookie|dfid|mid|signature|accesskey|qrcode|userid|guid|authorization|password|secret`
  0 处。

### 5.3 单测与范围

- `DiagnosticsRedactor` 单测覆盖 URL 查询/片段、content URI、userinfo、token/cookie/dfid/
  mid/signature/accesskey/qrcode/userid/guid/password/secret/authorization、控制字符和
  长度；`DiagnosticLog` 覆盖 120 条环、条目标题和 detail 脱敏、在线 hash/本地无 hash、
  `clear()`；快照测试覆盖本地曲目只输出 `local`、不输出 URI、当前标题/错误文案脱敏、
  `waiting_for_network` 和 `retryCount`。
- 导出只验证了保存到 `Download` 的文件选择器路径；没有验证其他文档提供器、没有上传。
- 诊断事件只在内存，进程退出即丢失；不持久化崩溃/ANR 日志。

## 6. v0.6.0 → v0.7.0 覆盖升级

从公开 v0.6.0（`versionCode 6`）无卸载覆盖安装 v0.7.0 签名 release，安装器返回 Success，
`versionCode 7` / `versionName 0.7.0`。

升级前在 v0.6.0 上准备并确认：

- `免费可播` 的“播放全部”产生 8 首队列、当前索引 0、当前曲目《千与千寻 (钢琴纯音乐)》；
- 播放后暂停在 **16.684 秒**；收藏当前曲；主题切到**深色**；音质偏好切到**无损**。

升级后启动确认：

- 启动后**没有** PlaybackService 服务记录，也没有 MediaSession 的活动播放状态；不自动
  出声；首页迷你播放器显示原曲和“未取链”/“播放”；
- “我的”页仍显示“深色 · 点击切换”和“当前：无损”；诊断弹窗队列仍为“8 首 · 当前索引 0 ·
  列表循环 · v0.7.0(release)”；
- 播放器仍显示原曲 00:16 暂停进度，顶栏为“取消收藏”（收藏保留）；
- 点击播放后 release 取得实际“无损 · 378 kbps”并进入 `PLAYING`（偏好无损并不伪造档位，
  此次上游确实返回无损）。

![升级后首页恢复播放器与原曲（暂停）](screenshots/v0.7-upgrade-home.png)

![升级后深色主题与无损偏好保留](screenshots/v0.7-upgrade-settings.png)

![release 升级后播放器与真实无损档位](screenshots/v0.7-release-lossless.png)

## 7. 存储写满、真实网络与其他注入

- 存储写满：`LibraryStoreFailureTest` 注入 `SQLiteFullException`，写入失败只提示“本次
  改动可能未保存”、不崩溃；`PlaybackManager` 收集包含“存储”的 store message 并写入
  diagnostics（代码路径），**v0.7 未在 WSA 做真实填盘**。
- Wi‑Fi/蜂窝切换：WSA 无蜂窝；本轮用 debug 网络回调和本地解析注入模拟，未做真实物理
  切换。v0.6 的无效 Private DNS 离线模拟本轮未重跑。
- 真实上游超时/403/缺字段/地区/权益/登录/解码失败：本轮主要用注入和既有真实上游
  行为覆盖；没有把每一种都在真实线路上自然复现。

## 8. 未通过/未覆盖清单

1. 完整连续 3 首自动跳过与队尾不回绕的 WSA 链路（宿主失焦打断，见 §4）。
2. 离线 >120s 恢复后保持暂停、不自动出声（只有策略单测）。
3. 60 分钟/至少 20 首稳定网络连续播放；后台/息屏/Activity 重建回归。
4. 真实 Wi‑Fi/蜂窝切换、实机存储写满；v0.7 的 412dp 窄屏/紧凑横屏错误布局。
5. 诊断导出到非 Download 的文档提供器、持久化/崩溃采集（明确不做自动上传）。
6. 现有 v0.4/v0.5/v0.6 继承限制：测试账号付费权益/真实试听/真实 20028 成功路径、
   实体硬件、真实断网形态、封面磁盘缓存、歌词匹配启发式等。

## 9. 复现命令（摘录）

```powershell
# 构建与测试（签名变量来自本机 signing.env，不写入仓库）
$env:ANDROID_HOME = 'C:\Users\Admin\Android\Sdk'
$env:GRADLE_OPTS = '-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT'
.\gradlew.bat :app:testDebugUnitTest :app:lintVitalRelease :app:assembleRelease --offline

# Debug 故障注入：冷启动时
adb -s 127.0.0.1:58526 shell am start -S -n com.yanmusic.mobile/com.yanmusic.engine.app.MusicActivity \
  --es debug_resolve_fault "timeout:3"
# 播放中注入（仅 debug 接收器；release 不存在）：
adb -s 127.0.0.1:58526 shell am broadcast -a com.yanmusic.mobile.DEBUG_FAULTS \
  -p com.yanmusic.mobile --es debug_resolve_fault "cdn:20"
adb -s 127.0.0.1:58526 shell am broadcast -a com.yanmusic.mobile.DEBUG_FAULTS \
  -p com.yanmusic.mobile --es debug_action network_down

# 核对 release
& "$env:ANDROID_HOME\build-tools\35.0.0\aapt2.exe" dump badging app\build\outputs\apk\release\app-release.apk
& "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" verify --print-certs app\build\outputs\apk\release\app-release.apk
& "$env:ANDROID_HOME\build-tools\35.0.0\zipalign.exe" -c -P 16 4 app\build\outputs\apk\release\app-release.apk
```

## 10. 结论口径

v0.7.0 作为公开预览包交付：可安装、可覆盖升级、Release 不含 debug 注入入口；已把“网络
不好时会坏”推进到“可分类、有限重试、可取消、可脱敏导出”。由于 §8 列出的退出门项目
尚未在 WSA 完成，不把 v0.7.0 记为“全部退出门通过”，后续轮次仍需在可用真机/网络条件下
补齐这些验证；本记录不降低 v0.8/v0.9 的桌面端对齐与发布候选门槛。
