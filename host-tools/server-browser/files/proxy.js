#!/usr/bin/env node
// DSH 服务器浏览器 · 仅本机 HTTP 代理（tinyproxy 装不上时的后备）。
// 支持 CONNECT（HTTPS/WSS）与绝对地址的普通 HTTP 请求；只监听 127.0.0.1。
// 给 DSH 移动端 1.0.5+ 内置浏览器「经 DSH 宿主」线路用（App 经加密预览管道连到这里）。
// 可选 UPSTREAM_PROXY=http://[user:pass@]host:port 再转给上游代理。
'use strict';
const http = require('http');
const net = require('net');

const HOST = process.env.PROXY_HOST || '127.0.0.1';
const PORT = +(process.env.PROXY_PORT || 8888);
const UP = process.env.UPSTREAM_PROXY ? new URL(process.env.UPSTREAM_PROXY) : null;
const upAuth = UP && UP.username ? 'Basic ' + Buffer.from(decodeURIComponent(UP.username) + ':' + decodeURIComponent(UP.password)).toString('base64') : null;

function dialTarget(host, port, cb) {
  if (!UP) {
    const s = net.connect({ host, port: +port }, () => cb(null, s, Buffer.alloc(0)));
    s.once('error', (e) => cb(e));
    return;
  }
  const s = net.connect({ host: UP.hostname, port: +(UP.port || 80) });
  s.once('error', (e) => cb(e));
  s.once('connect', () => {
    s.write(`CONNECT ${host}:${port} HTTP/1.1\r\nHost: ${host}:${port}\r\n` + (upAuth ? `Proxy-Authorization: ${upAuth}\r\n` : '') + '\r\n');
    let buf = Buffer.alloc(0);
    const onData = (d) => {
      buf = Buffer.concat([buf, d]);
      const i = buf.indexOf('\r\n\r\n'); if (i < 0) return;
      s.removeListener('data', onData);
      const line = buf.slice(0, buf.indexOf('\r\n')).toString();
      if (!/^HTTP\/1\.[01] 200/.test(line)) { s.destroy(); return cb(new Error('upstream: ' + line)); }
      cb(null, s, buf.slice(i + 4));
    };
    s.on('data', onData);
  });
}

const server = http.createServer((req, res) => {
  let u;
  try { u = new URL(req.url); } catch { res.writeHead(400); return res.end('absolute URL required'); }
  if (u.protocol !== 'http:') { res.writeHead(400); return res.end('only http:// here; use CONNECT for https'); }
  const headers = { ...req.headers }; delete headers['proxy-connection']; delete headers['proxy-authorization'];
  dialTarget(u.hostname, u.port || 80, (err, sock, rest) => {
    if (err) { res.writeHead(502, { 'content-type': 'text/plain' }); return res.end('proxy: ' + err.message); }
    const up = http.request({ createConnection: () => { if (rest.length) sock.unshift(rest); return sock; }, method: req.method, path: u.pathname + u.search, headers });
    up.on('response', (r) => { res.writeHead(r.statusCode, r.headers); r.pipe(res); });
    up.on('error', (e) => { if (!res.headersSent) res.writeHead(502); res.end('proxy: ' + e.message); });
    req.pipe(up);
  });
});

server.on('connect', (req, client, head) => {
  const [host, port] = req.url.split(/:(?=\d+$)/);
  dialTarget(host, port || 443, (err, sock, rest) => {
    if (err) { client.end('HTTP/1.1 502 Bad Gateway\r\n\r\n'); return; }
    client.write('HTTP/1.1 200 Connection Established\r\n\r\n');
    if (rest.length) client.write(rest);
    if (head && head.length) sock.write(head);
    sock.pipe(client); client.pipe(sock);
    sock.on('error', () => client.destroy()); client.on('error', () => sock.destroy());
  });
});
server.on('clientError', (e, s) => s.destroy());
server.listen(PORT, HOST, () => console.log(`dsh-browser proxy on http://${HOST}:${PORT}` + (UP ? ' (via upstream)' : '')));
