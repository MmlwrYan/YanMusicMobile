# 微信登录中转服务（参考实现）

Android 端通过微信 OpenSDK 直接拉起微信 App 授权（`SendAuth`，不扫码）。移动应用的
**AppSecret 不进入 APK**，只部署在本目录的最小中转服务中：

```
App ──SendAuth──▶ 微信 App ──回调 code──▶ App
App ──POST /wechat/exchange {"code":"..."}──▶ 中转服务 ──sns/oauth2/access_token──▶ 微信
App ◀── {"openid":"...","access_token":"..."} ── 中转服务
App ──POST /v6/login_by_openplat（加密 params/pk/t1/t2/t3）──▶ 酷狗 ──▶ 酷狗账号会话
```

## 启动

要求 Node 18+（使用内置 `fetch`，无第三方依赖）：

```bash
WECHAT_APP_ID=wx你的移动应用AppID \
WECHAT_APP_SECRET=你的移动应用AppSecret \
HOST=127.0.0.1 PORT=8787 \
node server.mjs
```

生产环境请放在 HTTPS 反向代理（Nginx/Caddy/云函数网关）之后，只暴露
`POST /wechat/exchange`；App 只接受 `https://` 中转地址（本机联调放行
`http://127.0.0.1` / `http://localhost`）。

## 接口契约

- 请求：`POST /wechat/exchange`，`Content-Type: application/json`，正文 `{"code":"<微信授权 code>"}`
- 成功：HTTP 200，`{"openid":"...","access_token":"..."}`
- 失败：HTTP 4xx/5xx，`{"errcode":40029,"error":"invalid_code"}` 等；App 侧映射为可读文案
  （`invalid_code` / `code_used` / `not_configured` / `rate_limited` / `upstream_error`）。
- 服务不记录 code、AppSecret、access_token 或请求体；响应带 `Cache-Control: no-store`。

## 构建 App 时注入配置

不要提交凭据到仓库；用环境变量或 Gradle 属性注入：

```bash
export WECHAT_APP_ID=wx你的移动应用AppID
export WECHAT_RELAY_URL=https://relay.example.com
./gradlew.bat :app:assembleRelease
# 或 -PWECHAT_APP_ID=... -PWECHAT_RELAY_URL=...
```

未注入时登录页“微信登录”显示“此安装包未配置微信登录”，不会发起假授权。
`WECHAT_RELAY_URL` 可带或不带 `/wechat/exchange` 后缀，App 会自动补齐。

## 微信开放平台绑定信息

- 包名：`com.yanmusic.mobile`
- 签名 MD5：`9F:92:32:2C:1C:FA:4C:F3:6A:AC:88:BA:91:66:24:07`（与发布签名证书一致）
- 回调 Activity：`com.yanmusic.mobile.wxapi.WXEntryActivity`（已注册，`exported=true`）
- Android 11+ 已声明 `<queries><package android:name="com.tencent.mm"/></queries>`

若更换签名证书，需先在微信开放平台更新应用签名 MD5，否则微信会拒绝授权回调。
