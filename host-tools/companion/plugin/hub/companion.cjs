#!/usr/bin/env node
'use strict';
// DSH Mobile Companion —— 服务器扩展包的纯 Node 部分（零 npm 依赖，Node ≥ 22）。
// 模块：credentials（凭据库 + dsh-credentials MCP）、connectors（GitHub / Gmail / Google Drive / 阿里云盘 MCP）、terminal（PTY）、
//       agents（Agent 管理 + 多 Agent 协作群，1.0.8 起）。
// 全部只监听 127.0.0.1：手机 App 经 DSH 移动端插件的加密预览管道访问；DSH agent 经本机 MCP 地址访问。
//
//   HUB  127.0.0.1:8932  /api/*（App 管理，需 x-companion-token）  /mcp/<name>（MCP，Streamable HTTP）  /oauth/google/callback
//   TERM 127.0.0.1:8933  /term/（xterm.js 页面）  /term/ws（PTY WebSocket，需票据）
//   AGENTS 127.0.0.1:8934（仅 root 安装：agents 以 --agent-user 单独运行，hub 带 x-agents-secret 转发 /api/agents* /api/groups*；
//          非 root / 插件形态 agents 直接在 hub 进程里）
const http = require('http');
const fs = require('fs');
const os = require('os');
const path = require('path');
const crypto = require('crypto');
const { Vault, normSite, hostMatches } = require('./lib/vault.cjs');
const { createMcpHandler } = require('./lib/mcp.cjs');
const { fillLogin, cdpUp } = require('./lib/cdp.cjs');
const { totp } = require('./lib/totp.cjs');
const { createConnectors } = require('./lib/connectors.cjs');
const { createTerminal, sign } = require('./lib/terminal.cjs');
const { createAgents, handleAgentsHttp } = require('./lib/agents.cjs');
const { listenSd, activated } = require('./lib/sdlisten.cjs');

const VERSION = require('./package.json').version;
const PHONE_WAIT_MS = +(process.env.COMPANION_PHONE_WAIT_MS || 120000);

function send(res, code, body, type = 'application/json; charset=utf-8') {
  const buf = Buffer.from(typeof body === 'string' ? body : JSON.stringify(body));
  res.writeHead(code, { 'content-type': type, 'content-length': buf.length, 'cache-control': 'no-store', 'x-content-type-options': 'nosniff' });
  res.end(buf);
}
function readJson(req, limit = 2 << 20) {
  return new Promise((resolve, reject) => {
    let n = 0; const chunks = [];
    req.on('data', (c) => { n += c.length; if (n > limit) { reject(Object.assign(new Error('body too large'), { status: 413 })); req.destroy(); } else chunks.push(c); });
    req.on('end', () => { try { const s = Buffer.concat(chunks).toString('utf8'); resolve(s ? JSON.parse(s) : {}); } catch (e) { reject(Object.assign(new Error('bad json'), { status: 400 })); } });
    req.on('error', reject);
  });
}
function portUp(port) {
  return new Promise((r) => { const s = require('net').connect(port, '127.0.0.1'); s.setTimeout(800); s.on('connect', () => { s.destroy(); r(true); }); s.on('error', () => r(false)); s.on('timeout', () => { s.destroy(); r(false); }); });
}

function startCompanion(opts = {}) {
  const o = {
    host: '127.0.0.1', hubPort: 8932, termPort: 8933, agentsPort: 8934, agentsSecret: '', cdpPort: 9222, mcpBrowserPort: 8931, mode: 'standalone',
    modules: ['credentials', 'connectors'], terminalSecret: '', log: (...a) => console.log('[companion]', ...a), ...opts,
  };
  const mods = new Set(o.modules);
  const servers = [];
  let vault = null, connectors = null, term = null, agents = null;
  const pending = new Map(); // 手机审批请求 id -> { id, site, username, purpose, at, resolve }
  const claimFails = []; // 设备码输错的时间戳（限流，1.0.11）

  if (mods.has('credentials') || mods.has('connectors')) {
    if (!o.dataDir) throw new Error('dataDir 未设置');
    vault = new Vault(o.dataDir);
    const downloadDir = o.downloadDir || path.join(os.tmpdir(), 'dsh-companion-files');
    fs.mkdirSync(downloadDir, { recursive: true }); try { fs.chmodSync(downloadDir, 0o1777); } catch (_) {}
    const ctx = { vault, port: o.hubPort, oauthPending: new Map(), downloadDir, denyDirs: [path.resolve(o.dataDir), ...(o.denyDirs || [])], audit: (e) => vault.audit(e) };
    if (mods.has('connectors')) connectors = createConnectors(ctx);
  }
  if (mods.has('terminal')) term = createTerminal({ secret: o.terminalSecret, shell: o.shell, python: o.python });
  // agents：hub 进程里（有凭据库时共用它存秘密）或独立服务（root 安装，以登录用户运行，自带加密库）
  const agentsStandalone = mods.has('agents') && !vault;
  if (mods.has('agents')) {
    const adir = o.agentsDataDir || (vault ? path.join(o.dataDir, 'agents') : path.join(o.dataDir || path.join(os.homedir(), '.dsh-companion'), 'agents'));
    const av = vault || new Vault(adir);
    agents = createAgents({ dataDir: adir, vault: av, dshBin: o.dshBin, extraPath: o.agentsPath, log: o.log, maxOutput: o.agentsMaxOutput, defaultTimeoutSec: o.agentsTimeoutSec, approvalTimeoutMs: o.approvalTimeoutMs });
    if (agentsStandalone && !o.agentsSecret) throw new Error('独立 agents 服务需要 AGENTS_SECRET');
  }
  const agentsProxy = !agents && vault && !!o.agentsSecret; // hub 转发到 8934

  const mcpUrl = (name) => `http://127.0.0.1:${o.hubPort}/mcp/${name}`;

  // ---------- dsh-credentials MCP ----------
  function askPhone(site, username, purpose) {
    const id = crypto.randomBytes(8).toString('hex');
    return new Promise((resolve) => {
      const rec = { id, site, username: username || '', purpose: String(purpose || '').slice(0, 300), at: Date.now(), expiresAt: Date.now() + PHONE_WAIT_MS, resolve };
      pending.set(id, rec);
      setTimeout(() => { if (pending.has(id)) { pending.delete(id); resolve({ timeout: true }); } }, PHONE_WAIT_MS);
    });
  }
  const credTools = () => [
    { name: 'list_sites', description: '列出可用的登录凭据：站点域名、用户名、保存在哪里（server=服务器可自动用，phone=需手机批准，both=两边都有）。不返回密码。', inputSchema: { type: 'object', properties: {} }, annotations: { readOnlyHint: true },
      handler: async () => vault.listMeta().map((c) => ({ site: c.site, username: c.username, storedOn: c.mode, totp: c.hasTotp, note: c.note })) },
    { name: 'fill_login', description: '在服务器浏览器（Chromium，CDP）当前页为指定站点填入用户名、密码（与 TOTP 验证码）并提交。密码不会返回给你。只会在域名匹配的页面上填写。「只存手机」的凭据会请求用户在手机上批准（最多等待约 2 分钟）。',
      inputSchema: { type: 'object', properties: { site: { type: 'string', description: '站点域名，如 github.com' }, url: { type: 'string', description: '可选：先在当前标签页打开这个登录页网址' }, username: { type: 'string', description: '可选：同一站点有多个账号时指定' }, purpose: { type: 'string', description: '为什么要登录（会显示在用户手机的批准弹窗上）' }, submit: { type: 'boolean', description: '填完是否提交，默认 true' } }, required: ['site'] },
      handler: async (a) => {
        const site = normSite(a.site);
        if (a.url) { let h = ''; try { h = new URL(a.url).hostname; } catch (_) {} if (!hostMatches(h, site)) throw new Error(`url 的域名 ${h || '?'} 不属于 ${site}`); }
        const browser = await cdpUp(o.cdpPort);
        if (!browser) throw new Error('服务器浏览器没有运行（需要 dsh-mobile-companion 的 --browser 模块，CDP 127.0.0.1:' + o.cdpPort + '）');
        const cands = vault.findForSite(site, a.username);
        if (!cands.length) { vault.audit({ kind: 'fill', site, purpose: a.purpose || '', result: 'no-credential' }); throw new Error(`没有 ${site} 的凭据。请用户在 DSH 移动端「凭据」页添加。`); }
        const srv = cands.find((c) => c.mode !== 'phone' && c.password);
        let secret, via;
        if (srv) { secret = { username: srv.username, password: srv.password, totpFn: srv.totp ? () => totp(srv.totp) : null }; via = 'server'; }
        else {
          const c = cands[0];
          vault.audit({ kind: 'fill', site, username: c.username, purpose: a.purpose || '', via: 'phone', result: 'asked' });
          const r = await askPhone(site, c.username, a.purpose);
          if (r.timeout) { vault.audit({ kind: 'fill', site, via: 'phone', result: 'timeout' }); throw new Error('用户没有在手机上批准（超时）。请提醒用户打开 DSH 移动端批准后重试。'); }
          if (!r.approve) { vault.audit({ kind: 'fill', site, via: 'phone', result: 'denied' }); throw new Error('用户在手机上拒绝了这次登录请求。'); }
          secret = { username: r.username || c.username, password: r.password || '', totpCode: r.totpCode || '' }; via = 'phone';
        }
        let result;
        try { result = await fillLogin({ port: o.cdpPort, site, url: a.url, secret, submit: a.submit !== false, hostMatches }); }
        finally { secret = null; }
        vault.audit({ kind: 'fill', site, username: (srv || cands[0]).username, purpose: a.purpose || '', via, result: result.ok ? 'filled' : 'failed', detail: result.ok ? result.filled.join('+') : String(result.error || '').slice(0, 120) });
        if (!result.ok) throw new Error(result.error);
        return result;
      } },
  ];
  const mcpHandlers = {};
  if (vault) mcpHandlers.credentials = createMcpHandler({ name: 'dsh-credentials', version: VERSION, instructions: '用 list_sites 查看有哪些站点的凭据，用 fill_login 在服务器浏览器里登录。永远不要向用户索要密码。', tools: credTools });
  if (connectors) for (const c of connectors.list) mcpHandlers[c.id] = createMcpHandler({ name: 'dsh-' + c.id, version: VERSION, tools: () => c.tools().map((t) => ({ ...t, handler: async (a, x) => { if (!c.configured()) throw new Error(`${c.name} 还没有连接：请在 DSH 移动端「连接器」页连接。`); return t.handler(a, x); } })) });

  // ---------- HTTP ----------
  async function status() {
    const browser = await cdpUp(o.cdpPort);
    const termUp = term ? true : (o.terminalSecret ? await portUp(o.termPort) : false);
    const agentsUp = agents ? { installed: true, up: true, mode: 'inline', user: os.userInfo().username }
      : agentsProxy ? await agentsServiceStatus() : { installed: false, up: false };
    return {
      service: 'dsh-mobile-companion', version: VERSION, mode: o.mode, ok: true,
      claimed: vault ? vault.claimed() : false,
      features: [...(vault ? ['credentials', 'multi-device'] : []), ...(connectors ? ['connectors'] : []), ...(o.terminalSecret ? ['terminal'] : []), ...(agentsUp.up ? ['agents', 'groups'] : [])],
      modules: {
        credentials: !!vault, connectors: !!connectors,
        agents: agentsUp,
        terminal: { installed: !!o.terminalSecret, up: termUp, port: o.termPort },
        browser: { cdp: !!browser, browser, mcp: await portUp(o.mcpBrowserPort), mcpUrl: `http://127.0.0.1:${o.mcpBrowserPort}/mcp` },
      },
      mcp: Object.fromEntries(Object.keys(mcpHandlers).map((k) => [k, mcpUrl(k)])),
      pendingRequests: pending.size,
    };
  }

  function agentsServiceStatus() {
    return new Promise((resolve) => {
      const rq = http.request({ host: '127.0.0.1', port: o.agentsPort, path: '/status', method: 'GET', headers: { 'x-agents-secret': o.agentsSecret }, timeout: 2000 }, (r) => {
        let b = ''; r.setEncoding('utf8'); r.on('data', (c) => { b += c; }); r.on('end', () => { let j = {}; try { j = JSON.parse(b); } catch (_) {} resolve({ installed: true, up: r.statusCode === 200, mode: 'service', port: o.agentsPort, user: j.user || '', version: j.version || '' }); });
      });
      rq.on('error', () => resolve({ installed: true, up: false, mode: 'service', port: o.agentsPort }));
      rq.on('timeout', () => { rq.destroy(); });
      rq.end();
    });
  }
  function proxyAgents(req, res, apiPath) {
    const headers = { 'x-agents-secret': o.agentsSecret, accept: req.headers.accept || 'application/json' };
    if (req.headers['content-type']) headers['content-type'] = req.headers['content-type'];
    if (req.headers['content-length']) headers['content-length'] = req.headers['content-length'];
    const up = http.request({ host: '127.0.0.1', port: o.agentsPort, path: apiPath, method: req.method, headers }, (r) => {
      res.writeHead(r.statusCode, { 'content-type': r.headers['content-type'] || 'application/json', 'cache-control': 'no-store', ...(r.headers['x-accel-buffering'] ? { 'x-accel-buffering': 'no' } : {}) });
      r.pipe(res);
    });
    up.on('error', (e) => { o.log('agents proxy error: ' + e.message); if (!res.headersSent) send(res, 503, { error: 'agents-service-down', message: 'Agent 服务（127.0.0.1:' + o.agentsPort + '）没有运行：在服务器上运行 sudo dsh-companion restart / agents service not running' }); else res.end(); });
    res.on('close', () => { if (!res.writableFinished) up.destroy(); });
    req.pipe(up);
  }

  async function connectorRow(c) {
    let st; try { st = await c.status(); } catch (e) { st = { connected: false, error: String(e.message || e) }; }
    return { id: c.id, name: c.name, auth: c.auth, group: c.group || '', mcpName: c.id === 'gdrive' ? 'gdrive' : c.id, mcpUrl: mcpUrl(c.id), ...st };
  }

  async function hubHandler(req, res) {
    const u = new URL(req.url, 'http://x');
    let p = u.pathname;
    if (p.startsWith('/api/v1/')) p = '/api/' + p.slice(8); else if (p.startsWith('/v1/')) p = '/api/' + p.slice(4); // 规范里的 /v1/agents 写法也认
    try {
      if (p === '/api/status' || p === '/') return send(res, 200, await status());
      if (p.startsWith('/mcp/')) {
        const h = mcpHandlers[p.slice(5).replace(/\/$/, '')];
        if (!h) return send(res, 404, { error: 'no such MCP server' });
        const body = req.method === 'POST' ? await readJson(req) : null;
        return h(req, res, body);
      }
      if (p === '/oauth/google/callback' && connectors) {
        const state = u.searchParams.get('state');
        const err = u.searchParams.get('error');
        let msg;
        try {
          if (err) throw new Error(err);
          const r = await finishGoogle(state, u.searchParams.get('code')); // state 决定是 gmail 还是 gdrive
          msg = `✅ 已授权 ${r.account || ''}，可以关闭这个页面回到 DSH 移动端。 / Authorized, you can close this page.`;
        } catch (e) { msg = '❌ 授权失败 / Authorization failed: ' + (e.message || e); }
        return send(res, 200, `<!doctype html><meta charset=utf-8><meta name=viewport content="width=device-width"><body style="font:16px system-ui;padding:24px">${msg.replace(/</g, '&lt;')}</body>`, 'text/html; charset=utf-8');
      }
      if (!p.startsWith('/api/')) return send(res, 404, { error: 'not found' });
      if (!vault) return send(res, 404, { error: 'credentials module not enabled' });

      if (p === '/api/claim' && req.method === 'POST') {
        const b = await readJson(req);
        let t = vault.claim(b.device);
        if (!t && b.code) {
          // 多设备（1.0.11）：凭一次性设备码加入；连续输错限流
          const now = Date.now();
          while (claimFails.length && now - claimFails[0] > 10 * 60 * 1000) claimFails.shift();
          if (claimFails.length >= 10) return send(res, 429, { error: 'too-many-attempts', message: '设备码输错次数太多，请 10 分钟后再试 / too many wrong codes, try again in 10 minutes' });
          t = vault.claimWithInvite(b.code, b.device);
          if (!t) { claimFails.push(now); return send(res, 403, { error: 'bad-code', message: '设备码不对或已过期（10 分钟有效、只能用一次）/ device code wrong or expired' }); }
          vault.audit({ kind: 'pair', device: String(b.device || '').slice(0, 64), via: 'device-code' });
          return send(res, 200, { token: t });
        }
        if (!t) return send(res, 409, { error: 'already-claimed', message: '这个扩展包已经和另一台设备配对。要再加一台设备：在已配对的设备上生成设备码，或在服务器上运行 sudo dsh-companion add-device，然后在新设备上输入设备码；换手机可运行 sudo dsh-companion reset-pairing 清除配对。' });
        vault.audit({ kind: 'pair', device: String(b.device || '').slice(0, 64) });
        return send(res, 200, { token: t });
      }
      if (!vault.checkAdmin(req.headers['x-companion-token'])) return send(res, 401, { error: 'unauthorized', claimed: vault.claimed() });

      const seg = p.split('/').filter(Boolean); // api, x, ...
      if (seg[1] === 'devices') {
        const me = vault.adminId(req.headers['x-companion-token']);
        if (req.method === 'GET' && !seg[2]) return send(res, 200, { items: vault.listAdmins().map((d) => ({ ...d, current: d.id === me })) });
        if (req.method === 'POST' && seg[2] === 'invite') {
          const dev = vault.listAdmins().find((d) => d.id === me);
          const r = vault.createInvite(dev ? dev.device : 'app');
          vault.audit({ kind: 'pair', action: 'invite', by: dev ? dev.device : '' });
          return send(res, 200, r);
        }
        if (req.method === 'DELETE' && seg[2]) {
          const ok = vault.removeAdmin(seg[2]);
          if (ok) vault.audit({ kind: 'pair', action: 'remove-device', id: seg[2] });
          return send(res, ok ? 200 : 404, { ok });
        }
        return send(res, 404, { error: 'not found' });
      }
      if (seg[1] === 'credentials') {
        if (req.method === 'GET') return send(res, 200, { items: vault.listMeta() });
        if (req.method === 'POST' || req.method === 'PUT') { const b = await readJson(req); const m = vault.upsert(b); vault.audit({ kind: 'credential', action: 'save', site: m.site, username: m.username, mode: m.mode }); return send(res, 200, m); }
        if (req.method === 'DELETE' && seg[2]) { const ok = vault.remove(seg[2]); if (ok) vault.audit({ kind: 'credential', action: 'delete', id: seg[2] }); return send(res, ok ? 200 : 404, { ok }); }
      }
      if (seg[1] === 'audit') return send(res, 200, { items: vault.readAudit(+(u.searchParams.get('limit') || 200)) });
      if (seg[1] === 'requests') {
        if (req.method === 'GET') return send(res, 200, { items: [...pending.values()].map(({ resolve, ...r }) => r) });
        if (req.method === 'POST' && seg[2]) {
          const r = pending.get(seg[2]); if (!r) return send(res, 404, { error: 'expired' });
          const b = await readJson(req); pending.delete(seg[2]);
          r.resolve({ approve: !!b.approve, username: b.username, password: b.password, totpCode: b.totpCode });
          return send(res, 200, { ok: true });
        }
      }
      if (seg[1] === 'agents' || seg[1] === 'groups') {
        if (agents) return await handleAgentsHttp(agents, req, res, seg.slice(1), u, readJson, send);
        if (agentsProxy) return proxyAgents(req, res, '/api/' + seg.slice(1).join('/') + u.search);
        return send(res, 404, { error: 'agents-not-installed', message: '没有安装 Agent / 协作群模块：重新运行安装命令并加 --agents / agents module not installed (re-run the installer with --agents)' });
      }
      if (seg[1] === 'terminal' && seg[2] === 'ticket' && req.method === 'POST') {
        if (!o.terminalSecret) return send(res, 404, { error: 'terminal-not-installed', message: '没有安装终端模块（--terminal）' });
        vault.audit({ kind: 'terminal', action: 'ticket' });
        return send(res, 200, { ticket: sign(o.terminalSecret), port: o.termPort });
      }
      if (seg[1] === 'connectors' && connectors) {
        if (!seg[2]) return send(res, 200, { items: await Promise.all(connectors.list.map(connectorRow)) });
        const c = connectors.get(seg[2]); if (!c) return send(res, 404, { error: 'no such connector' });
        const action = seg.slice(3).join('/');
        const b = req.method === 'POST' ? await readJson(req) : {};
        const fn = { configure: 'configure', 'auth/start': 'authStart', 'auth/poll': 'authPoll', 'auth/finish': 'authFinish', test: 'test', disconnect: 'disconnect' }[action];
        if (!action) return send(res, 200, await connectorRow(c));
        if (!fn || !c[fn]) return send(res, 404, { error: 'unsupported action' });
        let out;
        if (fn === 'authStart' && b.openInServerBrowser) {
          out = await c.authStart(b);
          const { openInBrowser } = require('./lib/cdp.cjs');
          try { await openInBrowser(o.cdpPort, out.authUrl || out.qrCodeUrl); out.openedInServerBrowser = true; } catch (e) { out.openedInServerBrowser = false; out.serverBrowserError = String(e.message || e); }
        } else out = await c[fn](b);
        if (fn === 'configure' || fn === 'disconnect') vault.audit({ kind: 'connector', connector: c.id, action: fn });
        return send(res, 200, { ...(out || {}), connector: await connectorRow(c) });
      }
      return send(res, 404, { error: 'not found' });
    } catch (e) {
      return send(res, e.status && e.status < 500 ? e.status : 500, { error: String(e.message || e), ...(e.code ? { code: e.code } : {}) });
    }
  }

  async function finishGoogle(state, code) {
    for (const c of connectors.list) {
      if (c.group !== 'google') continue;
      try { return await c.authFinish({ state, code }); } catch (e) { if (!/过期或不匹配/.test(e.message)) throw e; }
    }
    throw new Error('授权会话已过期，请在 App 里重新发起');
  }

  // name：systemd .socket 的 FileDescriptorName（hub / terminal / agents）；socket 激活时接管 systemd 的监听 fd（1.0.9）
  const startedAt = Date.now();
  function healthz(res, name) { return send(res, 200, { ok: true, service: 'dsh-mobile-companion', part: name, version: VERSION, pid: process.pid, uptimeMs: Date.now() - startedAt, socketActivated: activated() }); }
  function listen(port, handler, upgrade, name) {
    return new Promise((resolve, reject) => {
      const s = http.createServer((req, res) => {
        if (req.url === '/healthz' && req.method === 'GET') return healthz(res, name);
        Promise.resolve(handler(req, res)).catch((e) => { try { send(res, 500, { error: String(e.message || e) }); } catch (_) {} });
      });
      if (upgrade) s.on('upgrade', (req, sock, head) => { if (!upgrade(req, sock, head)) sock.destroy(); });
      listenSd(s, { name, port, host: o.host }, (err, how) => { if (err) return reject(err); servers.push(s); s.dshHow = how; resolve(s); });
    });
  }

  async function agentsServiceHandler(req, res) {
    const u = new URL(req.url, 'http://x');
    const given = String(req.headers['x-agents-secret'] || '');
    const ok = given.length === o.agentsSecret.length && crypto.timingSafeEqual(Buffer.from(given), Buffer.from(o.agentsSecret));
    if (!ok) return send(res, 401, { error: 'unauthorized' });
    if (u.pathname === '/status') return send(res, 200, { ok: true, service: 'dsh-companion-agents', version: VERSION, user: os.userInfo().username, features: agents.FEATURES });
    const seg = u.pathname.split('/').filter(Boolean);
    if (seg[0] !== 'api' || !['agents', 'groups'].includes(seg[1])) return send(res, 404, { error: 'not found' });
    try { return await handleAgentsHttp(agents, req, res, seg.slice(1), u, readJson, send); }
    catch (e) { return send(res, e.status && e.status < 500 ? e.status : 500, { error: String(e.message || e), ...(e.code ? { code: e.code } : {}) }); }
  }

  async function start() {
    if (agentsStandalone) { const sv = await listen(o.agentsPort, agentsServiceHandler, null, 'agents'); o.log(`agents http://${o.host}:${o.agentsPort} (user ${os.userInfo().username}; ${sv.dshHow})`); }
    if (vault) { const sv = await listen(o.hubPort, hubHandler, null, 'hub'); o.log(`hub http://${o.host}:${o.hubPort}  (MCP: ${Object.keys(mcpHandlers).join(', ')}; ${sv.dshHow})`); }
    if (term) {
      const sv = await listen(o.termPort, (req, res) => { if (!term.serveStatic(req, res)) send(res, 404, { error: 'not found' }); }, (req, sock, head) => term.handleUpgrade(req, sock, head), 'terminal');
      o.log(`terminal http://${o.host}:${o.termPort}/term/ (${sv.dshHow})`);
    }
    return api;
  }
  async function stop() { if (agents) agents.shutdown(); for (const s of servers) { if (s.closeAllConnections) s.closeAllConnections(); await new Promise((r) => s.close(r)); } if (term) term.closeAll(); for (const r of pending.values()) r.resolve({ timeout: true }); pending.clear(); }
  const api = { start, stop, status, vault: () => vault, agents: () => agents };
  return api;
}

module.exports = { startCompanion, VERSION };

// ---------- 命令行 ----------
if (require.main === module) {
  const env = process.env;
  const cmd = process.argv[2] || 'serve';
  const dataDir = env.COMPANION_DATA_DIR || path.join(os.homedir(), '.dsh-companion');
  if (cmd === 'add-device') {
    const v = new Vault(dataDir); const r = v.createInvite('server');
    console.log('设备码 / device code: ' + r.code);
    console.log('10 分钟内在新设备（如 DSH 桌面版）的扩展包页面输入，只能用一次 / enter it on the new device within 10 minutes, single use');
    process.exit(0);
  }
  if (cmd === 'reset-pairing') { const v = new Vault(dataDir); v.resetAdmins(); console.log('已清除手机配对，下次打开 App 会重新配对 / pairing cleared'); process.exit(0); }
  if (cmd === 'version') { console.log(VERSION); process.exit(0); }
  // 命令行参数优先于环境变量（systemd 的 EnvironmentFile 会覆盖 Environment=，所以各服务的模块用参数传）
  const argv = process.argv.slice(3); const arg = (k) => { const i = argv.indexOf(k); return i >= 0 ? argv[i + 1] || '' : null; };
  const mods = (arg('--modules') ?? env.COMPANION_MODULES ?? 'credentials,connectors,agents').split(',').map((s) => s.trim()).filter(Boolean);
  startCompanion({
    dataDir, modules: mods, mode: env.COMPANION_MODE || 'standalone',
    hubPort: +(env.COMPANION_PORT || 8932), termPort: +(env.COMPANION_TERM_PORT || 8933), cdpPort: +(env.CDP_PORT || 9222), mcpBrowserPort: +(env.MCP_PORT || 8931),
    terminalSecret: env.TERMINAL_SECRET || '', shell: env.COMPANION_SHELL || '', downloadDir: env.COMPANION_DOWNLOAD_DIR || '',
    agentsPort: +(arg('--agents-port') || env.COMPANION_AGENTS_PORT || 8934), agentsSecret: env.AGENTS_SECRET || '', agentsDataDir: arg('--agents-data-dir') || env.COMPANION_AGENTS_DATA_DIR || '',
    dshBin: env.COMPANION_DSH_BIN || '', agentsPath: (env.COMPANION_AGENTS_PATH || '').split(':').filter(Boolean),
    denyDirs: (env.COMPANION_DENY_DIRS || '').split(':').filter(Boolean),
  }).start().catch((e) => { console.error('[companion] 启动失败:', e.message); process.exit(1); });
  process.on('SIGTERM', () => process.exit(0));
}
