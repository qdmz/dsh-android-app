'use strict';
// 终端模块：127.0.0.1 上的 PTY over WebSocket（Python 标准库 pty 助手，免编译）。
// 鉴权：一次签发、短期有效的票据 t = base64url(exp.nonce).hmac，HMAC 密钥 TERMINAL_SECRET
//（一键包里由 root 写入 /etc/dsh-companion/terminal.env，经 systemd EnvironmentFile 传给两个服务）。
// 会话断线后 PTY 保留 10 分钟，同一会话 id 重连时回放最近输出（断线重连）。
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { spawn } = require('child_process');
const { accept } = require('./ws.cjs');

const KEEP_MS = 10 * 60 * 1000;
const SCROLLBACK = 256 * 1024;

function sign(secret, ttlMs = 12 * 3600 * 1000) {
  const body = Buffer.from(`${Date.now() + ttlMs}.${crypto.randomBytes(9).toString('base64url')}`).toString('base64url');
  return body + '.' + crypto.createHmac('sha256', secret).update(body).digest('base64url');
}
function verify(secret, t) {
  if (!secret || !t) return false;
  const [body, mac] = String(t).split('.');
  if (!body || !mac) return false;
  const want = crypto.createHmac('sha256', secret).update(body).digest('base64url');
  if (want.length !== mac.length || !crypto.timingSafeEqual(Buffer.from(want), Buffer.from(mac))) return false;
  const exp = +Buffer.from(body, 'base64url').toString().split('.')[0];
  return exp > Date.now();
}

function createTerminal({ secret, shell, python }) {
  const sessions = new Map(); // sid -> { proc, buf: Buffer[], size, ws, timer, exited }
  const helper = path.join(__dirname, 'dsh_pty_helper.py');
  const py = python || 'python3';

  function spawnSession(sid, rows, cols) {
    const proc = spawn(py, ['-S', '-B', helper], { stdio: ['pipe', 'pipe', 'pipe', 'pipe'], env: { ...process.env, ROWS: String(rows || 30), COLS: String(cols || 100), ...(shell ? { COMPANION_SHELL: shell } : {}), TERMINAL_SECRET: '' } });
    const s = { proc, buf: [], size: 0, ws: null, timer: null, exited: null };
    const push = (d) => {
      s.buf.push(d); s.size += d.length;
      while (s.size > SCROLLBACK && s.buf.length > 1) s.size -= s.buf.shift().length;
      if (s.ws && s.ws.isOpen()) s.ws.send(d);
    };
    proc.stdout.on('data', push);
    proc.stderr.on('data', push);
    proc.on('error', (e) => push(Buffer.from(`\r\n[终端启动失败：${e.message}（需要 python3）]\r\n`)));
    proc.on('exit', (code) => { s.exited = code == null ? 'signal' : code; if (s.ws && s.ws.isOpen()) { s.ws.send(JSON.stringify({ t: 'exit', code: s.exited })); s.ws.close(); } sessions.delete(sid); });
    sessions.set(sid, s);
    return s;
  }

  function handleUpgrade(req, socket, head) {
    const u = new URL(req.url, 'http://x');
    if (u.pathname !== '/term/ws') return false;
    const ws = accept(req, socket, head);
    if (!ws) return true;
    if (!verify(secret, u.searchParams.get('t'))) { ws.send(JSON.stringify({ t: 'err', msg: '终端票据无效或已过期，请在 App 里重新打开终端 / ticket invalid or expired' })); ws.close(4001); return true; }
    const sid = (u.searchParams.get('s') || 'default').replace(/[^A-Za-z0-9_-]/g, '').slice(0, 40) || 'default';
    let s = sessions.get(sid);
    const fresh = !s;
    if (!s) s = spawnSession(sid, +u.searchParams.get('rows'), +u.searchParams.get('cols'));
    if (s.ws && s.ws.isOpen()) s.ws.close(4000); // 同一会话只保留最新连接
    if (s.timer) { clearTimeout(s.timer); s.timer = null; }
    s.ws = ws;
    if (!fresh && s.buf.length) ws.send(Buffer.concat(s.buf)); // 回放
    ws.on('message', (m, isText) => {
      if (!isText) { s.proc.stdin.write(m); return; }
      let o; try { o = JSON.parse(m); } catch (_) { return; }
      if (o.t === 'i' && typeof o.d === 'string') s.proc.stdin.write(o.d);
      else if (o.t === 'r' && o.rows > 0 && o.cols > 0) { try { s.proc.stdio[3].write(`R ${o.rows | 0} ${o.cols | 0}\n`); } catch (_) {} }
      else if (o.t === 'kill') { try { s.proc.kill('SIGHUP'); } catch (_) {} }
    });
    ws.on('close', () => {
      if (s.ws !== ws) return;
      s.ws = null;
      s.timer = setTimeout(() => { try { s.proc.kill('SIGHUP'); } catch (_) {} sessions.delete(sid); }, KEEP_MS);
    });
    return true;
  }

  function serveStatic(req, res) {
    const u = new URL(req.url, 'http://x');
    if (!u.pathname.startsWith('/term')) return false;
    let rel = u.pathname.replace(/^\/term\/?/, '') || 'index.html';
    const root = path.join(__dirname, '..', 'terminal');
    const p = path.normalize(path.join(root, rel));
    if (!p.startsWith(root + path.sep)) { res.writeHead(403); res.end(); return true; }
    fs.readFile(p, (err, data) => {
      if (err) { res.writeHead(404); return res.end('not found'); }
      const type = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8' }[path.extname(p)] || 'application/octet-stream';
      res.writeHead(200, { 'content-type': type, 'cache-control': 'no-cache' }); res.end(data);
    });
    return true;
  }

  function info() { return { sessions: [...sessions.entries()].map(([id, s]) => ({ id, attached: !!(s.ws && s.ws.isOpen()) })) }; }
  function closeAll() { for (const s of sessions.values()) { try { s.proc.kill('SIGHUP'); } catch (_) {} } sessions.clear(); }
  return { handleUpgrade, serveStatic, info, closeAll };
}

module.exports = { createTerminal, sign, verify };
