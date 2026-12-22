// 插件形态的唤醒接口（1.0.9）：用假的 cordis ctx + 假 webServer 跑 plugin/lib/index.js。
//  ①插件形态：GET /api/dsh-companion/v1/wake 报 role=plugin、hubUp；内置 companion 被停后 POST 能重新拉起；
//  ②一键安装包在：插件不另起 hub（role=waker），POST 只运行固定的 <PREFIX>/bin/dsh-companion up --wait 15，不接受请求里的任何参数；
//  ③限频：4 秒内重复 POST 回 recent，不重复执行。
import { test } from 'node:test';
import assert from 'node:assert';
import fs from 'node:fs'; import os from 'node:os'; import path from 'node:path'; import net from 'node:net';
import { fileURLToPath, pathToFileURL } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const pluginUrl = pathToFileURL(path.join(here, '..', 'plugin', 'lib', 'index.js')).href;
const freePort = () => new Promise((r) => { const s = net.createServer(); s.listen(0, '127.0.0.1', () => { const p = s.address().port; s.close(() => r(p)); }); });

function fakeCtx() {
  const effects = []; const routes = [];
  const ctx = {
    get: (k) => (k === 'webServer' ? { register: (r) => { routes.push(r); return () => { routes.splice(routes.indexOf(r), 1); }; } } : undefined),
    effect: (fn) => { const d = fn(); effects.push(d); },
    logger: () => ({ info: () => {} }),
  };
  const call = async (method, url, body = '') => {
    const r = routes.find((x) => url === x.path || url.startsWith(x.path + '/'));
    if (!r) return { status: 404 };
    assert.equal(typeof r.auth === 'function' ? r.auth({ url }) : r.auth, 'required');
    let status = 0, out = '';
    const res = { writeHead: (c) => { status = c; }, end: (b) => { out = String(b || ''); } };
    await r.handler({ method, url, headers: {}, on() {} }, res);
    return { status, body: JSON.parse(out) };
  };
  const dispose = async () => { for (const d of effects) if (typeof d === 'function') await d(); await new Promise((r) => setTimeout(r, 300)); };
  return { ctx, routes, call, dispose };
}

test('插件形态：报状态；起不来（端口当时被占）时唤醒能重新拉起', async () => {
  const conf = fs.mkdtempSync(path.join(os.tmpdir(), 'wake-noconf-'));
  process.env.COMPANION_CONF_DIR = conf; // 空目录：没有一键安装包（同时避开本机真实的 /etc/dsh-companion）
  const mod = await import(pluginUrl + '?a');
  if (mod.findStandalone()) { console.log('# 跳过：本机有一键安装包配置'); return; }
  const port = await freePort();
  // 先占住端口：插件启动时发现被占，不起 hub（role idle）
  const socks = new Set();
  const blocker = net.createServer((c) => { socks.add(c); c.on('error', () => {}); }).listen(port, '127.0.0.1');
  await new Promise((r) => blocker.once('listening', r));
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'wake-plugin-'));
  const f = fakeCtx();
  mod.apply(f.ctx, { dataDir: dir, port, terminalPort: await freePort(), modules: ['credentials'] });
  try {
    await new Promise((r) => setTimeout(r, 900));
    const g0 = await f.call('GET', '/api/dsh-companion/v1/wake');
    assert.equal(g0.body.role, 'idle'); assert.equal(g0.body.hubUp, false);
    await new Promise((r) => { blocker.close(r); for (const c of socks) c.destroy(); });
    const p1 = await f.call('POST', '/api/dsh-companion/v1/wake');
    assert.equal(p1.body.mode, 'plugin'); assert.equal(p1.body.ok, true); assert.equal(p1.body.code, 'started'); assert.equal(p1.body.hubUp, true);
    const g = await f.call('GET', '/api/dsh-companion/v1/wake');
    assert.equal(g.body.role, 'plugin'); assert.equal(g.body.standalone, null);
    await new Promise((r) => setTimeout(r, 4200));
    const p2 = await f.call('POST', '/api/dsh-companion/v1/wake');
    assert.equal(p2.body.code, 'already-up');
    assert.equal((await f.call('GET', '/api/dsh-companion/v1/other')).status, 404);
  } finally { await f.dispose(); fs.rmSync(dir, { recursive: true, force: true }); delete process.env.COMPANION_CONF_DIR; }
});

test('一键安装包在：插件只当唤醒器，运行固定命令 dsh-companion up', async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'wake-sa-'));
  const prefix = path.join(root, 'opt'); const conf = path.join(root, 'etc'); const rec = path.join(root, 'ran.txt');
  fs.mkdirSync(path.join(prefix, 'bin'), { recursive: true }); fs.mkdirSync(conf);
  fs.writeFileSync(path.join(conf, 'config.env'), `COMPANION_VERSION=1.0.9\nCOMPANION_PREFIX=${prefix}\nCOMPANION_SYSTEM=1\n`);
  fs.writeFileSync(path.join(prefix, 'bin', 'dsh-companion'), `#!/bin/sh\necho "$@" >> ${rec}\necho "  ✓ hub 在线"\n`, { mode: 0o755 });
  process.env.COMPANION_CONF_DIR = conf;
  const mod = await import(pluginUrl + '?b');
  const hubPort = await freePort();
  const f = fakeCtx();
  mod.apply(f.ctx, { dataDir: path.join(root, 'data'), port: hubPort, modules: ['credentials'] });
  try {
    await new Promise((r) => setTimeout(r, 300));
    const g = await f.call('GET', '/api/dsh-companion/v1/wake');
    assert.equal(g.body.role, 'waker'); assert.equal(g.body.standalone.system, true); assert.equal(g.body.hubUp, false);
    assert.equal(fs.existsSync(path.join(root, 'data')), false, '不应另起第二套凭据库');
    const p = await f.call('POST', '/api/dsh-companion/v1/wake', '{"cmd":"rm -rf /"}');
    assert.equal(p.body.mode, 'standalone'); assert.equal(p.body.ok, true); assert.match(p.body.output, /hub 在线/);
    assert.equal(fs.readFileSync(rec, 'utf8').trim(), 'up --wait 15');
    const again = await f.call('POST', '/api/dsh-companion/v1/wake');
    assert.equal(again.body.code, 'recent');
    assert.equal(fs.readFileSync(rec, 'utf8').trim().split('\n').length, 1);
  } finally { await f.dispose(); fs.rmSync(root, { recursive: true, force: true }); delete process.env.COMPANION_CONF_DIR; }
});
