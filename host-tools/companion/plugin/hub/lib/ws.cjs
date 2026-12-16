'use strict';
// 极简 WebSocket 服务端（RFC 6455，文本/二进制帧、ping/pong、close；不支持扩展）。零依赖。
const crypto = require('crypto');
const { EventEmitter } = require('events');

function accept(req, socket, head) {
  const key = req.headers['sec-websocket-key'];
  if (!key || String(req.headers.upgrade).toLowerCase() !== 'websocket') { socket.end('HTTP/1.1 400 Bad Request\r\n\r\n'); return null; }
  const acc = crypto.createHash('sha1').update(key + '258EAFA5-E914-47DA-95CA-C5AB0DC85B11').digest('base64');
  socket.write(`HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ${acc}\r\n\r\n`);
  socket.setNoDelay(true);
  const ws = new EventEmitter();
  let buf = head && head.length ? Buffer.from(head) : Buffer.alloc(0);
  let frag = null; let closed = false;
  const frame = (op, payload) => {
    const len = payload.length; let hdr;
    if (len < 126) { hdr = Buffer.from([0x80 | op, len]); }
    else if (len < 65536) { hdr = Buffer.alloc(4); hdr[0] = 0x80 | op; hdr[1] = 126; hdr.writeUInt16BE(len, 2); }
    else { hdr = Buffer.alloc(10); hdr[0] = 0x80 | op; hdr[1] = 127; hdr.writeBigUInt64BE(BigInt(len), 2); }
    if (!socket.destroyed) socket.write(Buffer.concat([hdr, payload]));
  };
  ws.send = (data) => { if (closed) return; frame(typeof data === 'string' ? 1 : 2, typeof data === 'string' ? Buffer.from(data) : data); };
  ws.close = (code = 1000) => { if (closed) return; closed = true; const b = Buffer.alloc(2); b.writeUInt16BE(code); frame(8, b); socket.end(); ws.emit('close'); };
  ws.isOpen = () => !closed;
  socket.on('data', (d) => {
    buf = Buffer.concat([buf, d]);
    for (;;) {
      if (buf.length < 2) return;
      const fin = buf[0] & 0x80, op = buf[0] & 0x0f, masked = buf[1] & 0x80; let len = buf[1] & 0x7f; let off = 2;
      if (len === 126) { if (buf.length < 4) return; len = buf.readUInt16BE(2); off = 4; }
      else if (len === 127) { if (buf.length < 10) return; len = Number(buf.readBigUInt64BE(2)); off = 10; }
      if (len > 16 * 1024 * 1024) { socket.destroy(); return; }
      const mk = masked ? 4 : 0; if (buf.length < off + mk + len) return;
      let p = buf.slice(off + mk, off + mk + len);
      if (masked) { const m = buf.slice(off, off + 4); p = Buffer.from(p); for (let i = 0; i < p.length; i++) p[i] ^= m[i & 3]; }
      buf = buf.slice(off + mk + len);
      if (op === 8) { if (!closed) { closed = true; frame(8, Buffer.alloc(0)); socket.end(); ws.emit('close'); } return; }
      if (op === 9) { frame(10, p); continue; }
      if (op === 10) continue;
      if (op === 0) { if (!frag) continue; frag.parts.push(p); } else frag = { op, parts: [p] };
      if (fin) { const all = Buffer.concat(frag.parts); const o = frag.op; frag = null; ws.emit('message', o === 1 ? all.toString('utf8') : all, o === 1); }
    }
  });
  socket.on('close', () => { if (!closed) { closed = true; ws.emit('close'); } });
  socket.on('error', () => {});
  const ka = setInterval(() => { if (closed) return clearInterval(ka); frame(9, Buffer.alloc(0)); }, 25000);
  ws.on('close', () => clearInterval(ka));
  return ws;
}

module.exports = { accept };
