// systemd socket 激活（1.0.9）的沙箱模拟：Python 先在 127.0.0.1 上建监听套接字放到 fd 3，设 LISTEN_FDS/LISTEN_PID/LISTEN_FDNAMES 后 exec node，
// 等同 systemd 的做法。验证：①进程启动前就发出的请求（在 backlog 里排队）也能被应答；②/healthz 报 socketActivated；
// ③没有 LISTEN_* 时照常自己 listen；④LISTEN_PID 不是自己时不接管；⑤子进程环境里不再带 LISTEN_*。
import { test } from 'node:test';
import assert from 'node:assert';
import { spawn } from 'node:child_process';
import fs from 'node:fs'; import os from 'node:os'; import path from 'node:path'; import net from 'node:net';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const hub = path.join(here, '..', 'hub', 'companion.cjs');
const PY = `
import os, socket, sys, time
port = int(sys.argv[1]); delay = float(sys.argv[2]); name = sys.argv[3]; wrong_pid = sys.argv[4] == '1'
s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
s.bind(('127.0.0.1', port)); s.listen(64)
os.dup2(s.fileno(), 3); os.set_inheritable(3, True)
if s.fileno() != 3: s.close()
print('LISTENING', flush=True)
time.sleep(delay)
env = dict(os.environ)
env['LISTEN_FDS'] = '1'; env['LISTEN_PID'] = str(os.getpid() + (1 if wrong_pid else 0)); env['LISTEN_FDNAMES'] = name
os.execve(sys.argv[5], sys.argv[5:], env)
`;

function freePort() { return new Promise((r) => { const s = net.createServer(); s.listen(0, '127.0.0.1', () => { const p = s.address().port; s.close(() => r(p)); }); }); }
function waitLine(child, re, ms = 8000) {
  return new Promise((resolve, reject) => {
    let acc = ''; const t = setTimeout(() => reject(new Error('timeout waiting ' + re + ': ' + acc)), ms);
    const on = (d) => { acc += d; if (re.test(acc)) { clearTimeout(t); resolve(acc); } };
    child.stdout.on('data', on); child.stderr.on('data', on);
  });
}
function rawGet(port, p) {
  return new Promise((resolve, reject) => {
    const s = net.connect(port, '127.0.0.1'); let acc = '';
    s.on('connect', () => s.write(`GET ${p} HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n`));
    s.on('data', (d) => { acc += d; }); s.on('end', () => resolve(acc)); s.on('error', reject);
    s.setTimeout(15000, () => { s.destroy(); reject(new Error('rawGet timeout')); });
  });
}

async function runActivated({ name = 'hub', modules = 'credentials,connectors', wrongPid = false, delay = 1.5 } = {}) {
  const port = await freePort();
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'comp-sd-'));
  const env = { ...process.env, COMPANION_DATA_DIR: dir, COMPANION_PORT: String(port), COMPANION_TERM_PORT: String(port), COMPANION_AGENTS_PORT: String(port), TERMINAL_SECRET: 'x', AGENTS_SECRET: 'y' };
  const child = spawn('python3', ['-c', PY, String(port), String(delay), name, wrongPid ? '1' : '0', process.execPath, hub, 'serve', '--modules', modules], { env, stdio: ['ignore', 'pipe', 'pipe'] });
  await waitLine(child, /LISTENING/);
  return { port, child, dir, stop: () => { child.kill('SIGTERM'); fs.rmSync(dir, { recursive: true, force: true }); } };
}

test('hub 接管 systemd 交来的 fd，启动前排队的请求也被应答', async () => {
  const r = await runActivated();
  try {
    // node 还没起（python 在 sleep），这条连接在内核 backlog 里排队
    const early = rawGet(r.port, '/healthz');
    await waitLine(r.child, /systemd socket fd 3/);
    const text = await early;
    assert.match(text, /^HTTP\/1\.1 200/);
    const j = JSON.parse(text.slice(text.indexOf('\r\n\r\n') + 4));
    assert.equal(j.ok, true); assert.equal(j.part, 'hub'); assert.equal(j.socketActivated, true);
    const st = await (await fetch(`http://127.0.0.1:${r.port}/api/status`)).json();
    assert.equal(st.service, 'dsh-mobile-companion');
  } finally { r.stop(); }
});

test('终端与 agents 服务按 FileDescriptorName 接管', async () => {
  for (const [name, modules] of [['terminal', 'terminal'], ['agents', 'agents']]) {
    const r = await runActivated({ name, modules, delay: 0.2 });
    try {
      await waitLine(r.child, /systemd socket fd 3/);
      const j = await (await fetch(`http://127.0.0.1:${r.port}/healthz`)).json();
      assert.equal(j.part, name); assert.equal(j.socketActivated, true);
    } finally { r.stop(); }
  }
});

test('LISTEN_PID 不是自己时不接管（照常自己 listen，端口被占则启动失败）', async () => {
  const r = await runActivated({ wrongPid: true, delay: 0.2 });
  try {
    const out = await waitLine(r.child, /启动失败|EADDRINUSE|hub http/);
    assert.doesNotMatch(out, /systemd socket fd/);
  } finally { r.stop(); }
});

test('没有 LISTEN_* 时照常自己 listen；子进程拿不到 LISTEN_*', async () => {
  const port = await freePort();
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'comp-sd-'));
  const child = spawn(process.execPath, [hub, 'serve', '--modules', 'credentials'], { env: { ...process.env, COMPANION_DATA_DIR: dir, COMPANION_PORT: String(port) }, stdio: ['ignore', 'pipe', 'pipe'] });
  try {
    await waitLine(child, new RegExp(`127\\.0\\.0\\.1:${port}\\)`));
    const j = await (await fetch(`http://127.0.0.1:${port}/healthz`)).json();
    assert.equal(j.socketActivated, false);
  } finally { child.kill('SIGTERM'); fs.rmSync(dir, { recursive: true, force: true }); }
  // sdlisten 读完即从 process.env 删除
  const out = await new Promise((resolve) => {
    const c = spawn(process.execPath, ['-e', `require(${JSON.stringify(path.join(here, '..', 'hub', 'lib', 'sdlisten.cjs'))}); console.log(JSON.stringify({ f: process.env.LISTEN_FDS ?? null, p: process.env.LISTEN_PID ?? null }))`],
      { env: { ...process.env, LISTEN_FDS: '1', LISTEN_PID: '999999' } });
    let acc = ''; c.stdout.on('data', (d) => { acc += d; }); c.on('close', () => resolve(acc));
  });
  assert.deepEqual(JSON.parse(out), { f: null, p: null });
});
