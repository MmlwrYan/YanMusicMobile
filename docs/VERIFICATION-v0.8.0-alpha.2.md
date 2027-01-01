# v0.8.0-alpha.2 验证记录（2027-01-01）

> 范围：在 v0.8.0-alpha.1 基础上，实现“微信登录直接打开微信 App 授权”（OpenSDK 移动应用 +
> 最小中转 + 酷狗 `/v6/login_by_openplat`），并用用户提供的真实账号鉴权头在 WSA 上完成
> token 登录与主要账号上游链路验证；同时修复验证中发现的三处真实缺陷。
> **微信授权本身尚未完成真机验证**：仓库不包含 AppID/AppSecret/中转地址，用户稍后提供凭据
> 并部署中转后，需在实体安卓手机（已安装微信）上完成授权与登录验收。
>
> GitHub Release：[v0.8.0-alpha.2](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.2)（Release ID `506259076`，prerelease；APK 资产 digest `sha256:bae0507b013230b8484aa6f9fa19d01fc23c57aaad486dd0aa7121bed058374d`）

## 1. 本轮变更

1. **微信登录（直接打开微信，不扫码）**
   - 依赖 `com.tencent.mm.opensdk:wechat-sdk-android:6.8.44`（仅 `SendAuth` 授权，不接分享/支付）。
   - 构建期注入 `WECHAT_APP_ID` / `WECHAT_RELAY_URL`（环境变量或 `-P` 属性），生成
     `BuildConfig` 与 `WXEntryActivity` 回调 scheme；未注入时登录页显示“未配置微信登录”。
   - 新增 `WeChatLoginProtocol`（一次性 state 32 位 hex、HTTPS/loopback 中转地址校验、中转响应与
     错误码映射、SDK errCode 文案）、`WeChatAuth`（`WeChatConfig`、`WeChatAuthLauncher`、
     `AndroidWeChatAuthLauncher`、进程内 `WeChatAuthBus`）、`com.yanmusic.mobile.wxapi.WXEntryActivity`
     （`exported=true`、`singleTask`、`taskAffinity=com.yanmusic.mobile`，只回传 `SendAuth.Resp` 后关闭）。
   - Manifest 增加 `<queries><package android:name="com.tencent.mm"/></queries>`（Android 11+ 包可见性）。
   - `KugouProtocol.openPlatLoginBody` 按桌面 `server/module/login_openplat.js` 的 lite 分支构造
     `params`（AES-CBC-hex 加密 `{access_token}`）、`pk`（RSA 大写）、`t1/t2`、`t3`、`openid`、
     `force_login=1`、`partnerid=36`、`dev`、`clienttime_ms`；`KugouClient.loginByOpenPlat`
     走 `gateway.kugou.com/v6/login_by_openplat`（`x-router: login.user.kugou.com`），响应按通用登录会话解密。
   - `KugouClient.exchangeWeChatCode` 调中转 `POST <relay>/wechat/exchange {"code":...}` 换
     `openid/access_token`；AppSecret 不进入 APK、不写日志。
   - `AuthManager` 新增 `WeChatLoginPhase`/`WeChatLoginUiState` 与 `startWeChatLogin`/
     `cancelWeChatLogin`：配置检查 → 安装检查 → 生成并保存 expected state → `launchAuth`；
     收到 `WeChatAuthBus` 回调后校验 state/errCode/code → 中转换取 → `launchLogin(WECHAT)` 完成
     openplat 登录（安全验证重试复用同一份微信凭据，不重复使用一次性 code）；关闭/切页/登出/失效清理。
   - 登录页微信页签按桌面 `Login.vue` 微信页签设计语言改为真实 UI（绿色 `#07C160`、白色圆角卡片、
     状态字、刷新入口、主按钮、错误/取消/未配置/未安装微信提示），并加入“其他登录方式”图标项。
   - 新增 `tools/wechat-relay/server.mjs` 零依赖中转参考实现与说明。
2. **token / 短信验证码登录主机修正**
   - `login.user.kugou.com` 的 TLS 证书为 `*.kugou.com`，不匹配两级子域 `login.user.kugou.com`
     （WSA 实测 `SSLPeerUnverifiedException`），桌面端该接口直接用 HTTP。改为走证书匹配的
     `https://gateway.kugou.com` 并加 `x-router: login.user.kugou.com`，避免 token/手机号明文走 HTTP。
3. **会员身份显示修正**
   - “我的”页账号卡片原先用登录/资料响应里的旧 `vip_type` 判断，概念版账号该字段为 0，导致
     已有畅听/概念权益却显示“未开通会员”。改为与桌面 `Profile.vue` 一致，以 VIP 详情
     `busi_vip` 的 `tvip`/`svip` active 为准：昵称旁显示绿色“畅听”/橙色“概念”徽标，副标题显示
     “畅听会员 · 概念会员”；未加载完成/失败时分别显示“会员状态同步中/暂不可用”。
4. **已购音乐上游请求体修正**
   - 按桌面 `user_purchased_songs.js` / `user_purchased_albums.js` 补齐 `appid`（数值 3116）与
     `clientver`（字符串 11440）。缺字段时上游报 `json: cannot unmarshal string...`；修正后
     真实账号返回空列表并显示“暂无已购单曲/专辑”。

## 2. 构建与单测

- 单元测试 **185 例通过，0 失败**（alpha.1 为 176 例；新增 `KugouLoginProtocolTest` openplat
  固定向量 1 例、`WeChatLoginProtocolTest` 8 例）。
- `lintVitalRelease`、`assembleRelease` 通过；版本 `0.8.0-alpha.2` / `versionCode = 9`；
  签名证书不变（SHA-256 `c4f751fe…1d3a`）。
- 最终发布包未注入任何微信凭据：`WECHAT_APP_ID=""`、`WECHAT_RELAY_URL=""`，合并清单
  scheme 为占位 `wx`；含 `WXEntryActivity` 与 `com.tencent.mm` queries。

## 3. WSA 验证（Android 13 / API 33，1920×1080）

### 3.1 微信登录 UI 与回调边界

| 项目 | 结果 |
| --- | --- |
| 未配置构建打开“微信登录”页签 | 显示“此安装包未配置微信登录”、状态“未配置微信登录”、底部说明；不显示可点击的假授权按钮。见 `docs/screenshots/v0.8-wechat-unconfigured.png` |
| 占位配置构建（`wx0000000000000000` + `https://relay.example.com`，仅本地测试，未入库）点击“打开微信登录” | WSA 未安装微信 → 显示“未检测到微信客户端”“未安装微信客户端”、红色提示与“重新检测”按钮。见 `docs/screenshots/v0.8-wechat-not-installed.png` |
| 合并清单 | `WXEntryActivity` 已注册（exported/singleTask/taskAffinity/translucent），scheme 正确，`<queries>` 包含 `com.tencent.mm` |
| 外部 VIEW intent 直接拉起 `WXEntryActivity` | 无崩溃，Activity 立即结束，前台保持 `MusicActivity` |
| 真机微信授权 / 中转 / openplat | **未验证**：需真实 AppID/AppSecret 与已部署中转，且 WSA 无微信；待用户在实体手机验证 |

### 3.2 真实账号上游链路（用户提供的 token/userid 鉴权头）

测试使用用户提供的个人账号鉴权头（不写入仓库、文档或日志；登录后由 `AuthStore` 加密保存新会话）。
账号昵称“没摩拉勿扰”，登录后真实状态为畅听会员 + 概念会员有效。

| 链路 | 结果 |
| --- | --- |
| 手动 token 登录（`/v5/login_by_token`，经 gateway + x-router） | 成功：登录页自动关闭，“我的”页显示昵称/头像/已登录 |
| 资料与每日权益（`/v3/get_my_info`、VIP 详情、月记录） | 成功：畅听会员 1 天后到期、概念会员 6 小时后到期、“已领取今日畅听会员”；账号卡片显示“畅听”“概念”徽标与“畅听会员 · 概念会员”（见 `docs/screenshots/v0.8-token-me.png`） |
| 我最喜爱（收藏歌曲） | 成功：返回 1 首真实收藏《千与千寻 (钢琴纯音乐)》 |
| 私人 FM | 成功：返回真实推荐（红心 Radio《淘汰》） |
| 我的云盘 | 成功：容量 `0 B / 60.0 GB`、共 0 首、空态正确 |
| 一起听（发现房间） | 成功：返回 12 个真实房间与在播歌曲 |
| 已购音乐（单曲/专辑） | 修正请求体后成功：均返回空列表并显示“暂无已购单曲/专辑” |
| 登录态播放 | 免费曲《千与千寻》真实取链“无损 · 378 kbps”并播放；概念会员有效时 VIP 曲《晴天》真实取链“无损”并播放（时长 269,747 ms） |

### 3.3 未验证 / 已知限制

- 微信授权回调、中转 code 换 openid、`/v6/login_by_openplat` 真实登录：未验证（待凭据与真机）。
- 手机验证码发送/登录、账号密码登录：无真实手机号/密码，未做真实上游验证；发送验证码主机已按
  token 同样方式改为 gateway + x-router，仅通过协议单测。
- 已购音乐、云盘为空账号结果；上传、删除、创建房间、关注/收藏写入等写操作未用真实账号执行。
- 实体手机/竖屏未验证；UI 逐页对照桌面、v0.7.0 退出门余项仍未补齐。
