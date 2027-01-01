#!/usr/bin/env node
// YanMusic Mobile 微信登录最小中转参考实现（零依赖，Node 18+）。
//
// 作用：移动应用 AppSecret 只存在服务端；App 通过微信 OpenSDK 拿到一次性 code 后
// POST /wechat/exchange {"code":"..."}，这里调用微信 sns/oauth2/access_token 换取
// openid/access_token 并只把这两项返回给 App。App 再按桌面 login_openplat.js 的语义
// 调酷狗 /v6/login_by_openplat 换取酷狗会话。
//
// 用法：
//   WECHAT_APP_ID=wx... WECHAT_APP_SECRET=... PORT=8787 node server.mjs
// 生产部署必须置于 HTTPS 反向代理之后，并把 App 构建参数 WECHAT_RELAY_URL 指向该地址
// （例如 https://relay.example.com）。脚本不打印 code、secret、access_token 或请求体。

import http from 'node:http';

const APP_ID = (process.env.WECHAT_APP_ID || '').trim();
const APP_SECRET = (process.env.WECHAT_APP_SECRET || '').trim();
const PORT = Number(process.env.PORT || 8787);
const HOST = process.env.HOST || '127.0.0.1';
const MAX_BODY_BYTES = 4096;

function sendJson(res, status, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
    'Content-Length': Buffer.byteLength(body),
  });
  res.end(body);
}

function mapWeChatError(errcode) {
  switch (errcode) {
    case 40029:
      return { status: 400, error: 'invalid_code' };
    case 40163:
      return { status: 400, error: 'code_used' };
    case 45009:
      return { status: 429, error: 'rate_limited' };
    default:
      return { status: 400, error: 'upstream_error' };
  }
}

async function readBody(req) {
  let size = 0;
  const chunks = [];
  for await (const chunk of req) {
    size += chunk.length;
    if (size > MAX_BODY_BYTES) return null;
    chunks.push(chunk);
  }
  return Buffer.concat(chunks).toString('utf8');
}

const server = http.createServer(async (req, res) => {
  const path = (req.url || '').split('?')[0];
  if (req.method !== 'POST' || path !== '/wechat/exchange') {
    sendJson(res, 404, { error: 'not_found' });
    return;
  }
  if (!APP_ID || !APP_SECRET) {
    sendJson(res, 503, { error: 'not_configured' });
    return;
  }
  const raw = await readBody(req);
  if (raw === null) {
    sendJson(res, 413, { error: 'payload_too_large' });
    return;
  }
  let code = '';
  try {
    code = String(JSON.parse(raw || '{}').code || '').trim();
  } catch {
    code = '';
  }
  if (!code) {
    sendJson(res, 400, { error: 'invalid_code' });
    return;
  }

  const url = new URL('https://api.weixin.qq.com/sns/oauth2/access_token');
  url.searchParams.set('appid', APP_ID);
  url.searchParams.set('secret', APP_SECRET);
  url.searchParams.set('code', code);
  url.searchParams.set('grant_type', 'authorization_code');

  try {
    const upstream = await fetch(url, { method: 'POST' });
    const data = await upstream.json().catch(() => ({}));
    if (data.errcode) {
      const mapped = mapWeChatError(Number(data.errcode));
      sendJson(res, mapped.status, { errcode: Number(data.errcode), error: mapped.error });
      return;
    }
    if (!data.openid || !data.access_token) {
      sendJson(res, 502, { error: 'upstream_error' });
      return;
    }
    sendJson(res, 200, { openid: data.openid, access_token: data.access_token });
  } catch {
    sendJson(res, 502, { error: 'upstream_error' });
  }
});

server.listen(PORT, HOST, () => {
  console.log(`wechat relay listening on http://${HOST}:${PORT}`);
});
