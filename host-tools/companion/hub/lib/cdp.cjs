'use strict';
// 经 Chrome DevTools Protocol（127.0.0.1:CDP_PORT）在当前页填登录表单。零依赖：Node ≥22 自带 fetch / WebSocket。
// 秘密只经 Runtime.callFunctionOn 的参数（不拼进脚本源码）和 Input.insertText 传给浏览器，不写日志、不回给调用方。

const FILL_FN = String(function (creds) {
  const vis = (el) => { if (!el || el.disabled || el.readOnly) return false; const r = el.getBoundingClientRect(); const st = getComputedStyle(el); return r.width > 0 && r.height > 0 && st.visibility !== 'hidden' && st.display !== 'none'; };
  const all = (sel, root) => Array.from((root || document).querySelectorAll(sel)).filter(vis);
  const otpSel = 'input[autocomplete="one-time-code"],input[name*="otp" i],input[id*="otp" i],input[name*="totp" i],input[name*="2fa" i],input[name*="code" i][maxlength="6"],input[id*="code" i][maxlength="6"],input[inputmode="numeric"][maxlength="6"]';
  const pw = all('input[type="password"]')[0] || null;
  const otp = all(otpSel).filter((e) => e.type !== 'password')[0] || null;
  const form = (pw && pw.form) || (otp && otp.form) || null;
  let user = null;
  if (creds.wantUser) {
    const cands = all('input[type="email"],input[type="text"],input[type="tel"],input:not([type])', form || document)
      .filter((e) => e !== otp && !/search/i.test(e.name + e.id + e.type));
    const scored = cands.map((e) => { const s = (e.autocomplete + ' ' + e.name + ' ' + e.id + ' ' + (e.placeholder || '')).toLowerCase(); let n = 0; if (/user|email|login|account|phone|mobile|账号|用户|邮箱|手机/.test(s)) n += 5; if (pw && e.compareDocumentPosition(pw) & Node.DOCUMENT_POSITION_FOLLOWING) n += 2; return [n, e]; }).sort((a, b) => b[0] - a[0]);
    user = scored.length ? scored[0][1] : null;
  }
  const mark = (el, tag) => { if (el) el.setAttribute('data-dsh-fill', tag); };
  document.querySelectorAll('[data-dsh-fill]').forEach((e) => e.removeAttribute('data-dsh-fill'));
  mark(user, 'user'); mark(pw, 'pass'); mark(otp, 'otp');
  return JSON.stringify({ user: !!user, pass: !!pw, otp: !!otp, host: location.hostname, url: location.href });
});

const SUBMIT_FN = String(function () {
  const el = document.querySelector('[data-dsh-fill="pass"]') || document.querySelector('[data-dsh-fill="otp"]') || document.querySelector('[data-dsh-fill="user"]');
  if (!el) return 'none';
  const form = el.form;
  const btn = (form || document).querySelector('button[type="submit"],input[type="submit"]') ||
    Array.from((form || document).querySelectorAll('button,[role="button"]')).find((b) => /log ?in|sign ?in|continue|next|verify|submit|登录|登入|确定|继续|下一步|验证/i.test(b.textContent || b.value || ''));
  if (btn) { btn.click(); return 'button'; }
  if (form && form.requestSubmit) { form.requestSubmit(); return 'form'; }
  return 'enter';
});

class Cdp {
  constructor(port) { this.port = port; this.id = 0; this.pending = new Map(); }

  async open(urlHint) {
    const r = await fetch(`http://127.0.0.1:${this.port}/json/list`, { signal: AbortSignal.timeout(4000) });
    const list = (await r.json()).filter((t) => t.type === 'page' && t.webSocketDebuggerUrl);
    if (!list.length) throw new Error('服务器浏览器没有打开的标签页');
    const t = (urlHint && list.find((x) => x.url.startsWith(urlHint))) || list[0];
    this.target = t;
    this.ws = new WebSocket(t.webSocketDebuggerUrl);
    await new Promise((res, rej) => { this.ws.onopen = res; this.ws.onerror = () => rej(new Error('CDP 连接失败')); setTimeout(() => rej(new Error('CDP 连接超时')), 5000); });
    this.ws.onmessage = (ev) => {
      const m = JSON.parse(typeof ev.data === 'string' ? ev.data : Buffer.from(ev.data).toString());
      if (m.id && this.pending.has(m.id)) { const p = this.pending.get(m.id); this.pending.delete(m.id); m.error ? p.rej(new Error(m.error.message)) : p.res(m.result); }
    };
    return this;
  }

  send(method, params = {}) {
    const id = ++this.id;
    return new Promise((res, rej) => {
      this.pending.set(id, { res, rej });
      this.ws.send(JSON.stringify({ id, method, params }));
      setTimeout(() => { if (this.pending.has(id)) { this.pending.delete(id); rej(new Error(method + ' 超时')); } }, 15000);
    });
  }

  async eval(expr) {
    const r = await this.send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true });
    return r.result && r.result.value;
  }

  async call(fnSrc, args) {
    const doc = await this.send('Runtime.evaluate', { expression: 'document', returnByValue: false });
    const r = await this.send('Runtime.callFunctionOn', { objectId: doc.result.objectId, functionDeclaration: fnSrc, arguments: (args || []).map((v) => ({ value: v })), returnByValue: true, awaitPromise: true });
    return r.result && r.result.value;
  }

  async navigate(url) {
    await this.send('Page.enable');
    await this.send('Page.navigate', { url });
    await this.waitLoad();
  }

  async waitLoad(ms = 15000) {
    const t0 = Date.now();
    await sleep(300);
    while (Date.now() - t0 < ms) {
      try { if ((await this.eval('document.readyState')) === 'complete') return; } catch (_) {}
      await sleep(250);
    }
  }

  async typeInto(tag, text) {
    const ok = await this.eval(`(()=>{const e=document.querySelector('[data-dsh-fill="${tag}"]');if(!e)return false;e.focus();e.select&&e.select();return true})()`);
    if (!ok) return false;
    // 先清空（选中后插入会覆盖），再逐段插入：兼容 React/Vue 等受控输入
    await this.send('Input.insertText', { text: String(text) });
    await this.eval(`(()=>{const e=document.querySelector('[data-dsh-fill="${tag}"]');if(e){e.dispatchEvent(new Event('change',{bubbles:true}));}})()`);
    return true;
  }

  close() { try { this.ws && this.ws.close(); } catch (_) {} }
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/**
 * 在服务器浏览器当前页（或先打开 url）填写并提交。
 * secret = { username, password, totpCode? , totpFn? }，site 用来校验当前页域名（防钓鱼）。
 * 返回不含任何秘密的结果对象。
 */
async function fillLogin({ port, site, url, secret, submit = true, hostMatches }) {
  const c = await new Cdp(port).open();
  try {
    if (url) await c.navigate(url);
    let info = JSON.parse(await c.call(FILL_FN, [{ wantUser: !!secret.username }]));
    if (!hostMatches(info.host, site)) {
      return { ok: false, error: `当前页是 ${info.host}，不属于 ${site}，为安全起见没有填写。先打开 ${site} 的登录页，或在 fill_login 里传 url。`, url: info.url };
    }
    const filled = [];
    if (info.user && secret.username && await c.typeInto('user', secret.username)) filled.push('username');
    if (info.pass && secret.password && await c.typeInto('pass', secret.password)) filled.push('password');
    const code = () => secret.totpCode || (secret.totpFn ? secret.totpFn() : '');
    if (info.otp && code() && await c.typeInto('otp', code())) filled.push('totp');
    if (!filled.length) return { ok: false, error: '当前页没找到可填写的登录框（用户名/密码/验证码）', url: info.url };
    let submitted = null;
    if (submit) {
      submitted = await c.call(SUBMIT_FN, []);
      if (submitted === 'enter') await c.send('Input.dispatchKeyEvent', { type: 'keyDown', key: 'Enter', code: 'Enter', windowsVirtualKeyCode: 13 }).then(() => c.send('Input.dispatchKeyEvent', { type: 'keyUp', key: 'Enter', code: 'Enter', windowsVirtualKeyCode: 13 }));
      await sleep(1500); await c.waitLoad(8000);
      // 两步登录：先用户名后密码，或提交后出现验证码框
      for (let step = 0; step < 2; step++) {
        let again; try { again = JSON.parse(await c.call(FILL_FN, [{ wantUser: false }])); } catch (_) { break; }
        if (!hostMatches(again.host, site)) break;
        let more = false;
        if (again.pass && !filled.includes('password') && secret.password && await c.typeInto('pass', secret.password)) { filled.push('password'); more = true; }
        if (again.otp && !filled.includes('totp') && code() && await c.typeInto('otp', code())) { filled.push('totp'); more = true; }
        if (!more) break;
        await c.call(SUBMIT_FN, []); await sleep(1500); await c.waitLoad(8000);
      }
    }
    // 收尾：清掉标记属性
    try { await c.eval(`document.querySelectorAll('[data-dsh-fill]').forEach(e=>e.removeAttribute('data-dsh-fill'))`); } catch (_) {}
    let after = info.url; let title = '';
    try { after = await c.eval('location.href'); title = await c.eval('document.title'); } catch (_) {}
    return { ok: true, filled, submitted: !!submit, submitMethod: submitted, url: after, title };
  } finally { c.close(); }
}

async function cdpUp(port) {
  try { const r = await fetch(`http://127.0.0.1:${port}/json/version`, { signal: AbortSignal.timeout(1500) }); return r.ok ? (await r.json()).Browser || 'chromium' : ''; } catch (_) { return ''; }
}

async function openInBrowser(port, url) {
  const r = await fetch(`http://127.0.0.1:${port}/json/new?${encodeURIComponent(url)}`, { method: 'PUT', signal: AbortSignal.timeout(5000) });
  if (!r.ok) throw new Error('服务器浏览器打开网址失败：HTTP ' + r.status);
  return true;
}

module.exports = { fillLogin, cdpUp, openInBrowser, Cdp };
