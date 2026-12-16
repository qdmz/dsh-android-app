'use strict';
// RFC 6238 TOTP（SHA-1，6 位，30 秒），密钥为 Base32；也接受 otpauth:// URI。
const crypto = require('crypto');

function parseSecret(s) {
  s = String(s || '').trim();
  const o = { secret: s, digits: 6, period: 30, algorithm: 'sha1' };
  if (/^otpauth:\/\//i.test(s)) {
    const u = new URL(s);
    o.secret = u.searchParams.get('secret') || '';
    if (u.searchParams.get('digits')) o.digits = +u.searchParams.get('digits');
    if (u.searchParams.get('period')) o.period = +u.searchParams.get('period');
    if (u.searchParams.get('algorithm')) o.algorithm = u.searchParams.get('algorithm').toLowerCase();
  }
  o.secret = o.secret.replace(/[\s-]/g, '').replace(/=+$/, '').toUpperCase();
  return o;
}

function base32Decode(s) {
  const A = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
  let bits = 0, val = 0; const out = [];
  for (const ch of s) {
    const i = A.indexOf(ch);
    if (i < 0) throw new Error('TOTP 密钥不是有效的 Base32');
    val = (val << 5) | i; bits += 5;
    if (bits >= 8) { out.push((val >>> (bits - 8)) & 0xff); bits -= 8; }
  }
  return Buffer.from(out);
}

function totp(secret, now = Date.now()) {
  const o = parseSecret(secret);
  const key = base32Decode(o.secret);
  const counter = Math.floor(now / 1000 / o.period);
  const buf = Buffer.alloc(8);
  buf.writeUInt32BE(Math.floor(counter / 2 ** 32), 0);
  buf.writeUInt32BE(counter >>> 0, 4);
  const h = crypto.createHmac(o.algorithm, key).update(buf).digest();
  const off = h[h.length - 1] & 0x0f;
  const code = ((h.readUInt32BE(off) & 0x7fffffff) % 10 ** o.digits).toString().padStart(o.digits, '0');
  return code;
}

module.exports = { totp, base32Decode, parseSecret };
