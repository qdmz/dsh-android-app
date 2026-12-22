#!/usr/bin/env node
// DSH 服务器浏览器 · 网页服务（只绑 127.0.0.1）
//  - GET  /                 手机友好的 noVNC 查看页（viewer/）
//  - GET  /novnc/...        noVNC 静态文件（@novnc/novnc，MPL-2.0）
//  - WS   /websockify       WebSocket ⇄ 127.0.0.1:VNC_PORT（RFB 字节原样转发）
//  - GET  /api/status       各组件是否在线（显示、VNC、CDP、MCP、代理）
//  - GET  /api/tabs         标签页列表；POST /api/tab {action:new|activate|close, id?, url?}
//  - POST /api/type         {text}  经 CDP Input.insertText 输入到当前页（支持中文）
//  - POST /api/key          {key}   经 CDP 发按键（Enter/Backspace/Tab/Escape/ArrowUp…）
//  - POST /api/navigate     {url}   当前标签页打开网址
//  - POST /api/history      {action: back|forward|reload|stop}
//  - GET  /api/selection    当前页选中的文字（复制到手机用）
// 这个服务没有自己的鉴权：它只监听本机回环，手机经 DSH 移动端插件的加密预览管道访问。
'use strict';

const http = require('http');
const net = require('net');
const fs = require('fs');
const path = require('path');
const { WebSocketServer, WebSocket } = require('ws');

const env = process.env;
const HOST = env.WEB_HOST || '127.0.0.1';
const PORT = +(env.WEB_PORT || 6080);
const VNC_PORT = +(env.VNC_PORT || 5900);
const CDP_PORT = +(env.CDP_PORT || 9222);
const MCP_PORT = +(env.MCP_PORT || 8931);
const PROXY_PORT = +(env.PROXY_PORT || 0);
const VERSION = require('./package.json').version;
const NOVNC_DIR = path.join(__dirname, 'node_modules', '@novnc', 'novnc');
const VIEWER_DIR = path.join(__dirname, 'viewer');

const MIME = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.mjs': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8',
  '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png', '.ico': 'image/x-icon', '.wasm': 'application/wasm' };

function send(res, code, body, type = 'application/json; charset=utf-8') {
  const buf = Buffer.isBuffer(body) ? body : Buffer.from(typeof body === 'string' ? body : JSON.stringify(body));
  res.writeHead(code, { 'content-type': type, 'content-length': buf.length, 'cache-control': 'no-store', 'x-content-type-options': 'nosniff' });
  res.end(buf);
}

function serveFile(res, root, rel) {
  const p = path.normalize(path.join(root, rel));
  if (!p.startsWith(root + path.sep) && p !== root) return send(res, 403, { error: 'forbidden' });
  fs.stat(p, (err, st) => {
    if (err || !st.isFile()) return send(res, 404, { error: 'not-found', path: rel });
    res.writeHead(200, { 'content-type': MIME[path.extname(p)] || 'application/octet-stream', 'content-length': st.size, 'cache-control': 'no-cache' });
    fs.createReadStream(p).pipe(res);
  });
}

function readBody(req, limit = 1 << 20) {
  return new Promise((resolve, reject) => {
    let n = 0; const chunks = [];
    req.on('data', (c) => { n += c.length; if (n > limit) { reject(new Error('body too large')); req.destroy(); } else chunks.push(c); });
    req.on('end', () => { try { const s = Buffer.concat(chunks).toString('utf8'); resolve(s ? JSON.parse(s) : {}); } catch (e) { reject(e); } });
    req.on('error', reject);
  });
}

function tcpUp(port, host = '127.0.0.1', ms = 1500) {
  return new Promise((resolve) => {
    if (!port) return resolve(false);
    const s = net.connect({ port, host });
    const done = (v) => { s.destroy(); resolve(v); };
    s.setTimeout(ms, () => done(false));
    s.once('connect', () => done(true));
    s.once('error', () => done(false));
  });
}

function cdpHttp(pathname, method = 'GET', ms = 3000) {
  return new Promise((resolve, reject) => {
    const req = http.request({ host: '127.0.0.1', port: CDP_PORT, path: pathname, method, timeout: ms, agent: false }, (res) => {
      let b = ''; res.setEncoding('utf8'); res.on('data', (c) => (b += c));
      res.on('end', () => { if (res.statusCode >= 400) return reject(new Error(`CDP HTTP ${res.statusCode}: ${b.slice(0, 200)}`)); try { resolve(JSON.parse(b)); } catch { resolve(b); } });
    });
    req.on('timeout', () => req.destroy(new Error('CDP timeout')));
    req.on('error', reject);
    req.end();
  });
}

async function pages() {
  const list = await cdpHttp('/json/list');
  return (Array.isArray(list) ? list : []).filter((t) => t.type === 'page' && !String(t.url).startsWith('devtools://'));
}

// /json/list 按最近激活排序，第一个 page 就是用户眼前那一页。
async function activePage() {
  const p = await pages();
  if (!p.length) throw Object.assign(new Error('没有打开的标签页 / no open tab'), { code: 'no-tab' });
  return p[0];
}

function cdpSession(wsUrl) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(wsUrl, { perMessageDeflate: false, handshakeTimeout: 4000 });
    let id = 0; const pending = new Map();
    ws.on('message', (d) => {
      let m; try { m = JSON.parse(d.toString()); } catch { return; }
      const p = m.id && pending.get(m.id); if (!p) return;
      pending.delete(m.id); m.error ? p.reject(new Error(m.error.message || 'CDP error')) : p.resolve(m.result);
    });
    ws.on('close', () => { for (const p of pending.values()) p.reject(new Error('CDP closed')); pending.clear(); });
    ws.once('error', reject);
    ws.once('open', () => resolve({
      call(method, params = {}, ms = 8000) {
        return new Promise((res, rej) => {
          const i = ++id; pending.set(i, { resolve: res, reject: rej });
          ws.send(JSON.stringify({ id: i, method, params }));
          setTimeout(() => { if (pending.delete(i)) rej(new Error(`CDP ${method} timeout`)); }, ms);
        });
      },
      close() { try { ws.close(); } catch {} },
    }));
  });
}

async function withActivePage(fn) {
  const page = await activePage();
  const s = await cdpSession(page.webSocketDebuggerUrl);
  try { return await fn(s, page); } finally { s.close(); }
}

const KEYS = {
  Enter: { key: 'Enter', code: 'Enter', keyCode: 13, text: '\r' },
  Backspace: { key: 'Backspace', code: 'Backspace', keyCode: 8 },
  Tab: { key: 'Tab', code: 'Tab', keyCode: 9 },
  Escape: { key: 'Escape', code: 'Escape', keyCode: 27 },
  Delete: { key: 'Delete', code: 'Delete', keyCode: 46 },
  ArrowUp: { key: 'ArrowUp', code: 'ArrowUp', keyCode: 38 },
  ArrowDown: { key: 'ArrowDown', code: 'ArrowDown', keyCode: 40 },
  ArrowLeft: { key: 'ArrowLeft', code: 'ArrowLeft', keyCode: 37 },
  ArrowRight: { key: 'ArrowRight', code: 'ArrowRight', keyCode: 39 },
  PageDown: { key: 'PageDown', code: 'PageDown', keyCode: 34 },
  PageUp: { key: 'PageUp', code: 'PageUp', keyCode: 33 },
};

function normalizeUrl(u) {
  u = String(u || '').trim();
  if (!u) throw new Error('empty url');
  if (/^[a-z][a-z0-9+.-]*:/i.test(u)) return u;
  if (/^[\w.-]+(:\d+)?(\/.*)?$/.test(u) && u.includes('.')) return 'https://' + u;
  if (/^(localhost|\d+\.\d+\.\d+\.\d+)(:\d+)?(\/.*)?$/.test(u)) return 'http://' + u;
  return 'https://www.bing.com/search?q=' + encodeURIComponent(u);
}

async function status() {
  const [vnc, mcp, proxy] = await Promise.all([tcpUp(VNC_PORT), tcpUp(MCP_PORT), tcpUp(PROXY_PORT)]);
  let cdp = { port: CDP_PORT, up: false };
  try {
    const v = await cdpHttp('/json/version', 'GET', 2000);
    cdp = { port: CDP_PORT, up: true, browser: v.Browser, userAgent: v['User-Agent'] };
    const p = await pages();
    cdp.tabs = p.length; cdp.activeTitle = p[0]?.title || ''; cdp.activeUrl = p[0]?.url || '';
  } catch (e) { cdp.error = String(e.message || e); }
  return {
    ok: vnc && cdp.up,
    service: 'dsh-server-browser',
    version: VERSION,
    display: env.DISPLAY || '',
    resolution: env.RESOLUTION || '',
    scale: env.SCALE || '',
    vnc: { port: VNC_PORT, up: vnc, password: !!(env.VNC_PASSWORD_FILE && fs.existsSync(env.VNC_PASSWORD_FILE)) },
    cdp,
    mcp: { port: MCP_PORT, up: mcp, url: `http://127.0.0.1:${MCP_PORT}/mcp` },
    proxy: { port: PROXY_PORT || null, up: proxy },
    time: new Date().toISOString(),
  };
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, 'http://localhost');
  const p = url.pathname;
  try {
    if (req.method === 'GET' && (p === '/' || p === '/index.html')) return serveFile(res, VIEWER_DIR, 'index.html');
    if (p === '/favicon.ico') { res.writeHead(204); return res.end(); }
    if (req.method === 'GET' && p.startsWith('/viewer/')) return serveFile(res, VIEWER_DIR, p.slice('/viewer/'.length));
    if (req.method === 'GET' && p.startsWith('/novnc/')) return serveFile(res, NOVNC_DIR, decodeURIComponent(p.slice('/novnc/'.length)));
    if (p === '/api/status') return send(res, 200, await status());
    if (p === '/api/tabs') return send(res, 200, { tabs: (await pages()).map((t) => ({ id: t.id, title: t.title, url: t.url })) });
    if (req.method !== 'POST') return send(res, 404, { error: 'not-found' });
    const body = await readBody(req);
    if (p === '/api/type') {
      const text = String(body.text ?? '');
      await withActivePage((s) => s.call('Input.insertText', { text }));
      return send(res, 200, { ok: true, length: text.length });
    }
    if (p === '/api/key') {
      const k = KEYS[body.key]; if (!k) return send(res, 400, { error: 'unknown-key', keys: Object.keys(KEYS) });
      await withActivePage(async (s) => {
        const base = { key: k.key, code: k.code, windowsVirtualKeyCode: k.keyCode, nativeVirtualKeyCode: k.keyCode };
        await s.call('Input.dispatchKeyEvent', { type: k.text ? 'keyDown' : 'rawKeyDown', ...base, ...(k.text ? { text: k.text, unmodifiedText: k.text } : {}) });
        await s.call('Input.dispatchKeyEvent', { type: 'keyUp', ...base });
      });
      return send(res, 200, { ok: true });
    }
    if (p === '/api/navigate') {
      const target = normalizeUrl(body.url);
      try { await withActivePage((s) => s.call('Page.navigate', { url: target }, 15000)); }
      catch (e) { if (e.code !== 'no-tab') throw e; await cdpHttp('/json/new?' + encodeURIComponent(target), 'PUT'); }
      return send(res, 200, { ok: true, url: target });
    }
    if (p === '/api/history') {
      const a = body.action;
      await withActivePage(async (s) => {
        if (a === 'reload') return s.call('Page.reload', {});
        if (a === 'stop') return s.call('Page.stopLoading', {});
        const h = await s.call('Page.getNavigationHistory');
        const idx = h.currentIndex + (a === 'back' ? -1 : 1);
        if (h.entries[idx]) await s.call('Page.navigateToHistoryEntry', { entryId: h.entries[idx].id });
      });
      return send(res, 200, { ok: true });
    }
    if (p === '/api/tab') {
      if (body.action === 'new') { await cdpHttp('/json/new?' + encodeURIComponent(body.url ? normalizeUrl(body.url) : 'about:blank'), 'PUT'); return send(res, 200, { ok: true }); }
      if (body.action === 'activate' && body.id) { await cdpHttp('/json/activate/' + encodeURIComponent(body.id)); return send(res, 200, { ok: true }); }
      if (body.action === 'close' && body.id) { await cdpHttp('/json/close/' + encodeURIComponent(body.id)); return send(res, 200, { ok: true }); }
      return send(res, 400, { error: 'bad-tab-action' });
    }
    if (p === '/api/selection') {
      const r = await withActivePage((s) => s.call('Runtime.evaluate', { expression: 'String(window.getSelection ? window.getSelection() : "")', returnByValue: true }));
      return send(res, 200, { text: r?.result?.value || '' });
    }
    return send(res, 404, { error: 'not-found' });
  } catch (e) {
    return send(res, e.code === 'no-tab' ? 409 : 502, { error: e.code || 'failed', message: String(e.message || e) });
  }
});

// /websockify：WebSocket ⇄ VNC TCP。一个浏览器连接 = 一条 VNC 连接（x11vnc -shared）。
const wss = new WebSocketServer({ noServer: true, perMessageDeflate: false, handleProtocols: (protocols) => (protocols.has('binary') ? 'binary' : false) });
server.on('upgrade', (req, socket, head) => {
  const p = new URL(req.url, 'http://localhost').pathname;
  if (p !== '/websockify') { socket.destroy(); return; }
  wss.handleUpgrade(req, socket, head, (ws) => {
    const tcp = net.connect({ host: '127.0.0.1', port: VNC_PORT });
    tcp.setNoDelay(true);
    const pendingWs = [];
    let tcpReady = false;
    tcp.on('connect', () => { tcpReady = true; for (const b of pendingWs) tcp.write(b); pendingWs.length = 0; });
    tcp.on('data', (d) => { if (ws.readyState === WebSocket.OPEN) ws.send(d, { binary: true }); });
    tcp.on('close', () => ws.close());
    tcp.on('error', () => ws.close(1011, 'vnc unreachable'));
    ws.on('message', (d) => { const b = Buffer.isBuffer(d) ? d : Buffer.from(d); tcpReady ? tcp.write(b) : pendingWs.push(b); });
    ws.on('close', () => tcp.destroy());
    ws.on('error', () => tcp.destroy());
  });
});

// systemd socket 激活（1.0.7）：dsh-browser-web.socket 先占住 127.0.0.1:6080，第一条连接把本服务（连同显示/VNC/Chromium）拉起，
// 监听套接字作为 fd 3 交过来；不是 socket 激活启动的就照常自己 listen。
const SD_FD = (+env.LISTEN_FDS > 0 && +env.LISTEN_PID === process.pid) ? 3 : null;
delete env.LISTEN_FDS; delete env.LISTEN_PID; delete env.LISTEN_FDNAMES;
const onListen = () => console.log(`dsh-server-browser web ${VERSION} on http://${HOST}:${PORT}${SD_FD != null ? ' (systemd socket)' : ''} (vnc ${VNC_PORT}, cdp ${CDP_PORT}, mcp ${MCP_PORT})`);
if (SD_FD != null) server.listen({ fd: SD_FD }, onListen); else server.listen(PORT, HOST, onListen);
