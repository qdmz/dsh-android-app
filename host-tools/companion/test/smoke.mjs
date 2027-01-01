// CI 冒烟测试（不需要 Chromium / 网络）：配对、凭据增删、list_sites 不泄露密码、fill_login 无浏览器时给出明确错误、终端 PTY 回显、伪造票据被拒。
import assert from 'node:assert';
import { createRequire } from 'node:module';
import fs from 'node:fs'; import os from 'node:os'; import path from 'node:path';
const require = createRequire(import.meta.url);
const { startCompanion } = require('../hub/companion.cjs');
const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'comp-smoke-'));
const c = startCompanion({ dataDir: dir, modules: ['credentials', 'connectors', 'terminal'], hubPort: 18952, termPort: 18953, cdpPort: 18999, terminalSecret: 'smoke-secret', log: () => {} });
await c.start();
const H = 'http://127.0.0.1:18952';
const j = async (p, o = {}) => { const r = await fetch(H + p, { ...o, headers: { 'content-type': 'application/json', ...(o.headers || {}) } }); const t = await r.text(); return { status: r.status, body: t ? JSON.parse(t) : null, text: t }; };
try {
  assert.equal((await j('/api/status')).body.service, 'dsh-mobile-companion');
  const tok = (await j('/api/claim', { method: 'POST', body: '{"device":"ci"}' })).body.token; assert.ok(tok);
  assert.equal((await j('/api/claim', { method: 'POST', body: '{}' })).status, 409);
  const A = { 'x-companion-token': tok };
  // 多设备（1.0.11）：已配对设备签发一次性设备码 → 新设备凭码认领；码只能用一次；错码 403；设备列表 / 移除
  assert.ok((await j('/api/status')).body.features.includes('multi-device'));
  const inv = (await j('/api/devices/invite', { method: 'POST', headers: A, body: '{}' })).body; assert.match(inv.code, /^[A-Z2-9]{4}-[A-Z2-9]{4}$/);
  assert.equal((await j('/api/claim', { method: 'POST', body: JSON.stringify({ device: 'x', code: 'AAAA-AAAA' }) })).status, 403);
  const tok2 = (await j('/api/claim', { method: 'POST', body: JSON.stringify({ device: 'desk', code: inv.code.toLowerCase() }) })).body.token; assert.ok(tok2 && tok2 !== tok);
  assert.equal((await j('/api/claim', { method: 'POST', body: JSON.stringify({ device: 'again', code: inv.code }) })).status, 403);
  assert.ok(!fs.readFileSync(path.join(dir, 'device-invites.json'), 'utf8').includes(inv.code.replace('-', '')));
  const devs = (await j('/api/devices', { headers: { 'x-companion-token': tok2 } })).body.items; assert.deepEqual(devs.map((d) => d.device), ['ci', 'desk']); assert.ok(devs[1].current && !devs[0].current);
  assert.equal((await j('/api/devices/' + devs[1].id, { method: 'DELETE', headers: A })).status, 200);
  assert.equal((await j('/api/credentials', { headers: { 'x-companion-token': tok2 } })).status, 401);
  await j('/api/credentials', { method: 'POST', headers: A, body: JSON.stringify({ id: 'a', site: 'https://www.example.com/login', username: 'u', password: 'TOP-SECRET-1', totp: 'JBSWY3DPEHPK3PXP', mode: 'both' }) });
  const raw = fs.readFileSync(path.join(dir, 'vault.json.enc')); assert.ok(!raw.includes('TOP-SECRET-1'), 'vault must be encrypted');
  assert.equal(fs.statSync(path.join(dir, 'vault.key')).mode & 0o777, 0o600);
  const list = await j('/api/credentials', { headers: A }); assert.equal(list.body.items[0].site, 'example.com'); assert.ok(!list.text.includes('TOP-SECRET'));
  const rpc = (name, method, params) => j('/mcp/' + name, { method: 'POST', body: JSON.stringify({ jsonrpc: '2.0', id: 1, method, params }) });
  assert.equal((await rpc('credentials', 'initialize', {})).body.result.serverInfo.name, 'dsh-credentials');
  const ls = await rpc('credentials', 'tools/call', { name: 'list_sites', arguments: {} }); assert.ok(!ls.text.includes('TOP-SECRET') && ls.text.includes('example.com'));
  const fl = await rpc('credentials', 'tools/call', { name: 'fill_login', arguments: { site: 'example.com' } }); assert.ok(fl.body.result.isError && /服务器浏览器/.test(fl.text));
  const gh = await rpc('github', 'tools/call', { name: 'get_me', arguments: {} }); assert.ok(gh.body.result.isError && /还没有连接/.test(gh.text));
  const cn = await j('/api/connectors', { headers: A }); assert.deepEqual(cn.body.items.map((x) => x.id), ['github', 'gitee', 'gmail', 'gdrive', 'aliyundrive']);
  assert.equal((await j('/api/credentials/a', { method: 'DELETE', headers: A })).status, 200);
  const tk = (await j('/api/terminal/ticket', { method: 'POST', headers: A, body: '{}' })).body.ticket;
  const out = await new Promise((res, rej) => {
    const ws = new WebSocket(`ws://127.0.0.1:18953/term/ws?t=${tk}&s=ci&rows=24&cols=80`); ws.binaryType = 'arraybuffer'; let acc = '';
    ws.onopen = () => setTimeout(() => ws.send(JSON.stringify({ t: 'i', d: 'echo smoke-$((40+2))\n' })), 400);
    ws.onmessage = (e) => { if (typeof e.data !== 'string') acc += Buffer.from(e.data).toString(); if (acc.includes('smoke-42')) { ws.close(); res(acc); } };
    setTimeout(() => rej(new Error('terminal timeout: ' + acc)), 10000);
  });
  assert.ok(out.includes('smoke-42'));
  const bad = await new Promise((res) => { const ws = new WebSocket('ws://127.0.0.1:18953/term/ws?t=x.y&s=z'); ws.onmessage = (e) => res(String(e.data)); setTimeout(() => res(''), 3000); });
  assert.match(bad, /"t":"err"/);
  console.log('companion smoke OK');
} finally { await c.stop(); fs.rmSync(dir, { recursive: true, force: true }); }
process.exit(0);
