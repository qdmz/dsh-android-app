#!/usr/bin/env node
// 经 CDP 让 Chromium 正常退出（Browser.close），保证 cookie / 登录状态写盘。
// systemd 停止 dsh-browser-chromium 时先跑它（ExecStop），超时再由 systemd 发 SIGTERM。
'use strict';
const http = require('http');
const { WebSocket } = require('ws');
const port = +(process.env.CDP_PORT || 9222);
const bail = (code) => process.exit(code);
setTimeout(() => bail(1), 8000).unref();
http.get({ host: '127.0.0.1', port, path: '/json/version', agent: false, timeout: 2000 }, (res) => {
  let b = ''; res.on('data', (c) => (b += c));
  res.on('end', () => {
    let url; try { url = JSON.parse(b).webSocketDebuggerUrl; } catch { return bail(1); }
    const ws = new WebSocket(url, { perMessageDeflate: false });
    ws.on('open', () => ws.send(JSON.stringify({ id: 1, method: 'Browser.close' })));
    ws.on('close', () => bail(0));
    ws.on('error', () => bail(1));
  });
}).on('error', () => bail(1));
