'use strict';
// 凭据库：AES-256-GCM 加密的单个 JSON 文件；密钥是同目录下 32 字节随机文件（0600），只有服务本身的系统用户能读。
// 设计要点：
//  - 本模块从不把密码 / token 写日志；对外（HTTP API、MCP）只暴露元数据（站点、用户名、模式、时间）。
//  - 「只存手机」的凭据在这里只有元数据（站点 + 用户名），密码永远不会落到服务器磁盘。
//  - 审计记录（时间、站点、用途、结果）单独存 audit.jsonl，不含任何秘密。
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const MODES = ['phone', 'server', 'both'];

function writeAtomic(file, buf) {
  const tmp = file + '.tmp-' + process.pid;
  fs.writeFileSync(tmp, buf, { mode: 0o600 });
  fs.renameSync(tmp, file);
  try { fs.chmodSync(file, 0o600); } catch (_) {}
}

function normSite(s) {
  s = String(s || '').trim().toLowerCase();
  if (!s) return '';
  try { if (/^[a-z][a-z0-9+.-]*:\/\//.test(s)) s = new URL(s).hostname; } catch (_) {}
  s = s.replace(/^www\./, '').replace(/[/:].*$/, '');
  return s;
}

/** 当前页主机名是否属于该站点（相等或其子域）。用于防钓鱼：只在匹配的页面上填写。 */
function hostMatches(host, site) {
  host = String(host || '').toLowerCase().replace(/^www\./, '');
  site = normSite(site);
  return !!site && (host === site || host.endsWith('.' + site));
}

class Vault {
  constructor(dir) {
    this.dir = dir;
    fs.mkdirSync(dir, { recursive: true, mode: 0o700 });
    try { fs.chmodSync(dir, 0o700); } catch (_) {}
    this.keyFile = path.join(dir, 'vault.key');
    this.dataFile = path.join(dir, 'vault.json.enc');
    this.auditFile = path.join(dir, 'audit.jsonl');
    if (!fs.existsSync(this.keyFile)) writeAtomic(this.keyFile, crypto.randomBytes(32));
    this.key = fs.readFileSync(this.keyFile);
    if (this.key.length !== 32) throw new Error('vault.key 损坏（应为 32 字节）');
    this.data = this._load();
  }

  _load() {
    if (!fs.existsSync(this.dataFile)) return { v: 1, credentials: {}, connectors: {}, admins: [] };
    const raw = fs.readFileSync(this.dataFile);
    if (raw.length < 29 || raw.slice(0, 1).toString() !== '1') throw new Error('vault 文件格式不对');
    const iv = raw.slice(1, 13), tag = raw.slice(13, 29), ct = raw.slice(29);
    const d = crypto.createDecipheriv('aes-256-gcm', this.key, iv);
    d.setAuthTag(tag);
    const j = JSON.parse(Buffer.concat([d.update(ct), d.final()]).toString('utf8'));
    j.credentials ||= {}; j.connectors ||= {}; j.admins ||= [];
    return j;
  }

  save() {
    const iv = crypto.randomBytes(12);
    const c = crypto.createCipheriv('aes-256-gcm', this.key, iv);
    const ct = Buffer.concat([c.update(JSON.stringify(this.data), 'utf8'), c.final()]);
    writeAtomic(this.dataFile, Buffer.concat([Buffer.from('1'), iv, c.getAuthTag(), ct]));
  }

  // ---------- 管理员（App）令牌：首次认领，之后只认哈希 ----------
  claimed() { return this.data.admins.length > 0; }
  claim(deviceName) {
    if (this.claimed()) return null;
    const token = crypto.randomBytes(32).toString('base64url');
    this.data.admins.push({ hash: crypto.createHash('sha256').update(token).digest('hex'), device: String(deviceName || '').slice(0, 64), at: Date.now() });
    this.save();
    return token;
  }
  checkAdmin(token) {
    if (!token) return false;
    const h = crypto.createHash('sha256').update(String(token)).digest('hex');
    return this.data.admins.some((a) => a.hash.length === h.length && crypto.timingSafeEqual(Buffer.from(a.hash), Buffer.from(h)));
  }
  resetAdmins() { this.data.admins = []; this.save(); }

  // ---------- 站点凭据 ----------
  /** 只返回元数据，永不含密码 / TOTP 密钥。 */
  listMeta() {
    return Object.values(this.data.credentials).map((c) => ({
      id: c.id, site: c.site, username: c.username || '', mode: c.mode, note: c.note || '',
      hasPassword: !!c.password, hasTotp: !!c.totp, updatedAt: c.updatedAt || 0,
    })).sort((a, b) => a.site.localeCompare(b.site) || a.username.localeCompare(b.username));
  }

  upsert(input) {
    const site = normSite(input.site);
    if (!site) throw Object.assign(new Error('site 不能为空'), { status: 400 });
    const mode = MODES.includes(input.mode) ? input.mode : 'server';
    const id = String(input.id || crypto.randomBytes(8).toString('hex')).replace(/[^A-Za-z0-9_-]/g, '').slice(0, 40) || crypto.randomBytes(8).toString('hex');
    const prev = this.data.credentials[id] || {};
    const rec = { id, site, username: String(input.username ?? prev.username ?? ''), note: String(input.note ?? prev.note ?? '').slice(0, 500), mode, updatedAt: Date.now() };
    if (mode !== 'phone') {
      // 密码 / TOTP：传了就更新，没传保留旧值（便于只改备注）
      rec.password = input.password != null ? String(input.password) : (prev.password || '');
      rec.totp = input.totp != null ? String(input.totp).replace(/\s+/g, '').toUpperCase() : (prev.totp || '');
    }
    this.data.credentials[id] = rec; // mode=phone：只存元数据，旧的服务器端秘密随之抹掉
    this.save();
    return this.listMeta().find((m) => m.id === id);
  }

  remove(id) {
    if (!this.data.credentials[id]) return false;
    delete this.data.credentials[id];
    this.save();
    return true;
  }

  /** 内部使用：找出站点对应的凭据（含秘密）。site 可为域名或网址；username 可选。 */
  findForSite(site, username) {
    const s = normSite(site);
    const all = Object.values(this.data.credentials).filter((c) => c.site === s || s.endsWith('.' + c.site));
    const pick = username ? all.filter((c) => c.username === username) : all;
    return pick.sort((a, b) => b.site.length - a.site.length);
  }

  // ---------- 连接器秘密（token / refresh token / OAuth 客户端）----------
  connector(id) { return this.data.connectors[id] || null; }
  setConnector(id, obj) { if (obj == null) delete this.data.connectors[id]; else this.data.connectors[id] = obj; this.save(); }

  // ---------- 通用秘密（agent 的 apiKey / 敏感环境变量等）：只在服务内部读取，不经任何接口返回 ----------
  secret(key) { return (this.data.secrets || {})[key] || null; }
  setSecret(key, value) {
    this.data.secrets ||= {};
    if (value == null || value === '') delete this.data.secrets[key]; else this.data.secrets[key] = String(value);
    this.save();
  }

  // ---------- 审计 ----------
  audit(entry) {
    const e = { at: Date.now(), ...entry };
    for (const k of Object.keys(e)) if (/pass|secret|token|totp/i.test(k) && k !== 'totpUsed') delete e[k];
    try { fs.appendFileSync(this.auditFile, JSON.stringify(e) + '\n', { mode: 0o600 }); } catch (_) {}
    try { // 只留最近 2000 条
      const st = fs.statSync(this.auditFile);
      if (st.size > 600_000) { const lines = fs.readFileSync(this.auditFile, 'utf8').trim().split('\n').slice(-2000); writeAtomic(this.auditFile, lines.join('\n') + '\n'); }
    } catch (_) {}
  }
  readAudit(limit = 200) {
    try { return fs.readFileSync(this.auditFile, 'utf8').trim().split('\n').filter(Boolean).slice(-limit).map((l) => JSON.parse(l)).reverse(); } catch (_) { return []; }
  }
}

module.exports = { Vault, normSite, hostMatches, MODES };
