# v0.4.0 验证记录（登录与权益）

> 日期：2026-12-29  
> 分支：`android-native`  
> 测试包：`com.yanmusic.mobile`，`versionCode = 4`，`versionName = 0.4.0`  
> 环境：WSA Android 13 / API 33，x86_64；1600×900 应用视口（宿主窗口 1602×939）

## 结论

v0.4.0 的可选扫码登录、设备注册、权益取链、实际音质显示、账号清理、密文存储和 v0.3.0 →
v0.4.0 覆盖升级已在真实 WSA 环境验证。**付费权益、真实试听片段、真实 `20028` 验证成功
这三项没有通过验收**，因此本版本是带已知缺口的预览发布，不把 v0.4.0 路线图门槛标为全部完成。

| 门槛/场景 | 结果 | 证据 |
|---|---|---|
| 真实二维码生成、等待、授权成功 | 通过（扫码授权用桌面登录态调用参考实现模拟） | 二维码截图、账号卡片、`dfidLength=24` |
| 登录可选、匿名继续可用 | 通过 | 匿名 FLAC/320/128 与拒绝记录 |
| 匿名 128 / 320 / FLAC | 通过 | `标准 · 128 kbps`、`HQ · 320 kbps`、`无损 · 470 kbps` |
| 登录但无会员：免费 128/320/FLAC、实际降级 | 通过 | 登录后账号卡片、FLAC 播放、降级截图 |
| 登录但无会员：VIP/付费拒绝 | 通过 | 错误文案截图 |
| 已登录且有付费权益 | **未验证** | 账号 `vip_type=0`、已购歌曲/专辑为 0 |
| 真实试听片段 | **未验证** | 抽样 60 首付费曲目无真实短片段；仅单测 |
| 退出、切号、失效清理；收藏/队列保留 | 通过（切号取消路径也验证） | prefs、service、账号卡片 |
| 登录失效 `20018` | 通过（Debug 注入无效 token，真实接口拒绝） | 持久错误提示、只剩设备密文 |
| 验证容器取消/超时/域外导航拦截 | 通过（Debug 预览） | 两张容器截图、URL 策略单测 |
| 真实 `20028` 触发及验证成功重试 | **未验证** | 环境没有可复现事件 |
| v0.3.0 → v0.4.0 覆盖升级 | 通过 | `versionCode 3→4`、主题/队列/当前曲目恢复 |

## 1. 构建与测试

- `:app:testDebugUnitTest`：33 例通过。
  - `KugouClientTest` 7 例（含 Track albumId/albumAudioId 持久化）
  - `KugouProtocolTest` 12 例（新增：签名向量、最终 song URL 签名、二维码参数、状态解析、设备生成、AES 向量、权益/验证分类、试听判定、域名策略、凭据不进入签名体）
  - 既有引擎/参数测试 14 例
- `:app:lintVitalRelease` 通过；只出现既有的 Compose/通知 API 弃用警告。
- 签名 release：
  - 文件大小：**11,348,615 字节**
  - SHA-256：`489383ca57729ad5712ea79114b97319ffe9bf0c57c764a883d3edf65a8eb85d`
  - APK Signature Scheme v2 验证通过；证书 SHA-256 `c4f751fe1ae63b0e9e9feca92aa3dcd67e14b3a4a56467538a20e9ebbe461d3a`
  - `zipalign -c -P 16 -v 4` 通过。
  - APK 内没有新增 libmpv/Rust 原生库，仍只有 AndroidX 自带的 `libandroidx.graphics.path.so`。

产物：[YanMusicMobile-v0.4.0.apk](../artifacts/YanMusicMobile-v0.4.0.apk) ·
[SHA-256](../artifacts/YanMusicMobile-v0.4.0.apk.sha256)

## 2. 协议验证与修复过程

### 2.1 扫码登录与资料

1. App 从 `login-user.kugou.com/v2/qrcode` 取得二维码 PNG；界面直接显示上游 PNG，没有引入
   二维码库。二维码 key 不写日志。
2. 在 WSA 展示二维码后，从窗口截图解码得到短期 `qrcode` 字符串。
3. **没有实体酷狗 App 摄像头扫描**：用桌面端已有酷狗登录态，通过参考实现
   `login_qr_authorize` 对当前二维码执行授权，模拟“另一台设备已扫码并确认”。token 全程未打印。
4. App 轮询 `/v2/get_userinfo_qrcode` 收到状态 4，保存 Keystore 会话，随后
   `/v3/get_my_info` 成功返回昵称、头像与 `vip_type=0`。
5. 登录 1 次后卸载重装 debug（数据保留）和多次强制停止/启动，账号卡片仍从 Keystore
   恢复；不是只在内存里保存。

截图：[二维码登录](screenshots/v0.4-qr-login.png) ·
[登录后的账号卡片](screenshots/v0.4-account-card.png)

### 2.2 设备注册与 song URL 签名

- 首次取链前 `registerDevice` 成功返回 24 位 `dfid`；日志只记录
  `YanAuth: device registration ready dfidLength=24`，不记录 `dfid` 本身。
- 第一轮真实播放出现“权益不足”假象。通过参考实现捕获请求发现 `/v5/url` 实际发送了
  `signature` 参数（参考模块的 `notSign` 配置没有生效，`request.js` 实际检查的是
  `notSignature`），而 Android 第一版只发了 `key`。上游响应为 `errcode=20006 errmsg=err signature`。
- 修复：`requestSongUrl` 在构造包含 `key` 的最终参数后补上 Android 签名；修复后匿名与
  登录后的免费曲目均能取得真实 URL。
- 第二个修复：解析器增加 `errcode` 字段，原先只读 `error_code`；否则 `20006` 会被误判成
  “权益不足”。

对应固定向量（测试中的 fake device/session）：

```text
key       = 03ca2e557ab872735b6754292361f4eb
signature = 327dfde365a88c0e0c8bb7c07999d91d
```

### 2.3 免费曲目与 VIP 判定

通过真实设备/免费曲目、参考接口和 App 播放日志交叉验证：

| 场景 | App 实际结果 |
|---|---|
| 匿名 `未闻花名 (remix: 茅野愛衣)` 标准 | `标准 · 128 kbps`，进度推进 |
| 匿名同曲 HQ | `HQ · 320 kbps`，进度推进 |
| 匿名同曲无损 | `无损 · 470 kbps`，进度推进 |
| 登录但无会员，同曲标准/无损 | 标准 128、无损 470 均可播 |
| 登录但无会员，`River Flows In You`（VIP/付费） | 错误：`当前账号暂时无法播放这首歌，可能需要会员或购买权益` |
| 匿名同一 VIP 曲目 | 同样显示权益不足，不换 source |
| 偏好无损但 `未闻花名 (钢琴版)`（dylanf，权限 8） | 无损/320 被拒后回退到实际 128；界面显示 `标准 · 128 kbps` |
| 偏好无损但无 FLAC 的免费曲 | 显示 CDN 返回的 HQ 320，而不是偏好“无损” |

截图：[匿名免费 FLAC](screenshots/v0.4-anonymous-flac.png) ·
[登录后免费 FLAC](screenshots/v0.4-flac.png) ·
[无损受限后实际 128](screenshots/v0.4-quality-fallback.png) ·
[VIP/付费拒绝](screenshots/v0.4-rights-error.png)

### 2.4 失败提示可见性修复

真实测试发现：当曲目没有任何“音质/来源徽标”时，`PlayerQualityBadges` 提前返回，导致
`state.lastError` 不渲染。VIP 曲目恰好在首次加载时没有这些徽标，于是只看到暂停按钮。
已把错误文案移出提前返回条件；修复后 VIP 曲目截图可看到红色错误文案。

## 3. 账号与本地存储

### 3.1 密文与日志扫描

Debug 包可 `run-as` 读取应用私有 prefs，用于检查落盘结果（Release 包无此能力）：

```text
yan_music_auth.xml
  device_v1   valueLength=304  prefix=c27iIHfP0u...
  session_v1  valueLength=344  prefix=4N1Y+FqQ0x...
```

值均为 Keystore AES-GCM 密文；从测试账号的现有桌面登录态读取 token 后，只在命令内部做
子串比较，结果为：

```text
plaintextCredentialInPrefs=false
plaintextCredentialInLogcat=false
prefsHasSignatureParam=false
prefsHasSongUrlPath=false
prefsHasTokenEq=false
```

没有把账号 token、Cookie 或带签名查询参数的播放 URL 写入 SharedPreferences、队列快照或 logcat。

### 3.2 退出登录

- UI 账号卡片从“已登录”回到“未登录”；播放停止、媒体会话和前台服务消失。
- `dumpsys media_session` 不再有本应用的 `state`；`dumpsys activity services com.yanmusic.mobile`
  为 `(nothing)`。
- `yan_music_auth.xml` 只剩 `device_v1`；`session_v1` 已删除。
- 队列、当前曲目与最近/收藏数据没有被清空；迷你播放器保留 `后来`（暂停）作为当前曲目。

### 3.3 切换账号

- 当前实现选择“先清理旧会话，再打开新二维码”。实测点击“切换账号”后播放立即停止，
  背景账号卡片已经变为“未登录”，二维码对话框正常打开。
- 取消新二维码后保持未登录，队列/当前曲目保留；没有出现旧 token 或旧权益结论被继续使用。
- 本轮没有第二个不同账号可用于验证“不同账号权益隔离”，但清理动作与会话边界已通过
  退出和登录失效的同一条路径覆盖。

### 3.4 登录失效

- Debug 入口把保存的会话替换成无效 token（仍是加密落盘）后重启，`refreshProfile` 调用真实的
  `get_my_info` 得到 `20018` 类拒绝。
- 结果：账号回到未登录，“我的”页保留红色提示：
  `登录已失效，请重新扫码登录`；`session_v1` 被清除，`device_v1` 保留，队列/当前曲目保留。
- 截图：[登录失效提示](screenshots/v0.4-session-expired.png)

## 4. 受限安全验证容器

实现位置：

- [KugouVerificationPolicy](../app/src/main/java/com/yanmusic/engine/app/KugouVerificationPolicy.kt)
- [KugouVerificationDialog](../app/src/main/java/com/yanmusic/engine/app/KugouVerificationDialog.kt)
- `PlaybackManager.verificationRequests` + 用户确认后的 `retryAfterVerification`

验证点：

- URL 只允许 `https`、默认 443 端口、`kugou.com` 及其子域（含 `h5.kugou.com`）。
  `http://`、`evil-kugou.com`、`kugou.com.evil.example`、非 443 端口、`javascript:`、`file://`
  在单元测试中全部被拒绝。
- WebView 禁止文件/内容访问、混合内容、自动弹窗、多窗口与下载；不调用
  `addJavascriptInterface`，也没有任意 JS 桥。
- 每张验证页 180 秒超时；本轮 Debug 预览把超时缩短到 12 秒验证界面行为。
- Debug 预览命令（无 `ssa-code` 时也能单独验收容器）：

```text
adb shell am force-stop com.yanmusic.mobile
adb shell am start -n com.yanmusic.mobile/com.yanmusic.engine.app.MusicActivity \
  --es verification_preview bj_tx_event_preview_01 --el verification_timeout_ms 12000
```

实际观察：

1. 容器打开并尝试加载 `h5.kugou.com`；页面随后请求跳到 `a.app.qq.com`，被域名策略拦截，
   显示 `已拦截非酷狗域名：a.app.qq.com`，重试按钮禁用。
2. 12 秒后页面被超时遮罩替换，显示“验证等待已超时 / 请关闭后重新发起验证”，关闭按钮可用，
   重试按钮仍禁用。
3. 关闭后回到原界面；容器没有自动打开第二次或自动重试。
4. 用签名 Release 包携带同样的 `verification_preview` / `expire_session_preview` 启动时，
   仍直接进入普通首页，未弹验证容器；说明 Debug 验收入口在 Release 中确实被禁用。

说明：验证页的“取消”按钮与超时后的“关闭”按钮绑定同一个取消回调；本轮实际点击的是
超时后的“关闭”，未在超时前单独点击正常加载态的“取消”。两种情况都只关闭容器，不增加重试次数。

截图：[域外导航拦截](screenshots/v0.4-verification-domain-block.png) ·
[验证超时](screenshots/v0.4-verification-timeout.png)

**未通过/未验证**：没有触发真实的 `20028` + `ssa-code`，无法确认真实官方验证页在完成验证后
用户点击“我已完成，重试一次”能否恢复播放。预览 eventid 打开的页面实际跳向第三方域名且被
当前严格策略拦截，这也是发布说明中的已知限制；不能在后续文档中把这里写成“验证页面可用”。

## 5. 版本升级

1. 卸载 debug，安装签名 `artifacts/YanMusicMobile-v0.3.0.apk`。
2. 在 v0.3.0 中把主题切到深色并播放首页免费曲目，建立当前曲目与队列。
3. `adb install -r artifacts/YanMusicMobile-v0.4.0.apk` 覆盖安装。
4. 结果：
   - `versionCode 3 → 4`、`versionName 0.3.0 → 0.4.0`；
   - 深色主题仍保留；
   - 当前曲目 `404Hz 《空山野马 (纯音乐)》` 与队列恢复，处于暂停态、不自动出声；
   - v0.3 的 Track JSON 没有 `albumId`/`albumAudioId`，升级后按空值解码，仍能由 v0.4 重新
     注册设备并匿名取链播放（`HQ · 320 kbps`，播放进度推进）。
5. 截图：[升级后恢复](screenshots/v0.4-upgrade-restored.png)

## 6. 未通过项与未验证门槛

| 项目 | 状态 | 说明 |
|---|---|---|
| 已登录且有付费权益 | **未验证** | 测试账号无会员、无已购内容；“已登录但无权益”已单独记录 |
| 真实试听片段 | **未验证** | 对 60 首 VIP/付费候选请求试听入口，57 首返回 URL，但没有一首满足 `timeLength` 明显短于曲目或 `is_full_audio=0`；App 拒绝这些完整文件作为试听 |
| 真实 `20028` 成功验证 | **未验证** | 只有预览 eventid 下的容器行为与 URL 策略单测，没有真实 `ssa-code` 成功路径 |
| 不同账号之间的权益隔离 | **部分** | 退出/失效/切号清理已验证；没有第二个真实账号做交叉播放 |
| 实体手机/平板、摄像头扫码、蓝牙/来电 | **未验证** | 仍沿用 WSA 的硬件覆盖限制 |
| 通知栏按钮实体点击、锁屏、最近任务划卡 | **未验证** | v0.3 的已知限制仍在 |

## 7. 复现命令摘要

```powershell
# 单元测试、lint 与 release
$env:ANDROID_HOME = 'C:\Users\Admin\Android\Sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:GRADLE_OPTS = '-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT'
.\gradlew.bat :app:testDebugUnitTest :app:lintVitalRelease :app:assembleRelease --console=plain --no-daemon

# 签名与对齐（build-tools 35.0.0）
apksigner.bat verify --verbose --print-certs app\build\outputs\apk\release\app-release.apk
zipalign.exe -c -P 16 -v 4 app\build\outputs\apk\release\app-release.apk

# v0.3 → v0.4 升级
adb install -r artifacts\YanMusicMobile-v0.3.0.apk
adb install -r artifacts\YanMusicMobile-v0.4.0.apk
```

## 8. 复核时需要的注意点

- 二维码登录是“桌面登录态模拟另一设备授权”，不是实体手机摄像头；发布说明不要写成
  “已由实体酷狗 App 扫码验收”。
- 账号会话与设备标识不得出现在任何验证命令输出、Git 历史或文档；本次解码的二维码密钥只在
  临时目录使用，完成验证后应清理。
- 以 Release 包重测时，`verification_preview` 和 `expire_session_preview` 两个入口不应生效。
- 任何试听结果若只是 `free_part=true` 返回的完整文件，不得当作试听通过证据，也不得用于绕过权益。
