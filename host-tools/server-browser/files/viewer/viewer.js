// DSH 服务器浏览器 · 手机查看页：noVNC（触摸点击/拖动/双指滚动）+ 经 CDP 的文字输入、地址栏与标签页。
import RFB from '/novnc/core/rfb.js';
import KeyTable from '/novnc/core/input/keysym.js';

const $ = (id) => document.getElementById(id);
const screenEl = $('screen');
const statusEl = $('status');
const qs = new URLSearchParams(location.search);
let rfb = null;
let scaleMode = localStorage.getItem('dsh.scale') || 'fit';
let viewOnly = qs.get('view_only') === '1';
let retryTimer = null;
let retryDelay = 1000;

function toast(msg, ms = 2200) {
  const t = $('toast'); t.textContent = msg; t.classList.remove('hidden');
  clearTimeout(toast._t); toast._t = setTimeout(() => t.classList.add('hidden'), ms);
}
function setStatus(msg, err = false) {
  statusEl.textContent = msg || ''; statusEl.classList.toggle('hidden', !msg); statusEl.classList.toggle('err', err);
}
async function api(path, body) {
  const r = await fetch(path, body === undefined ? { cache: 'no-store' } : { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(body) });
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(j.message || j.error || ('HTTP ' + r.status));
  return j;
}
function copyToPhone(text) {
  try { if (window.DshApp && window.DshApp.copy) { window.DshApp.copy(text); return true; } } catch {}
  try { navigator.clipboard.writeText(text); return true; } catch {}
  const ta = $('clip-text'); ta.value = text; ta.removeAttribute('readonly'); ta.select();
  try { return document.execCommand('copy'); } finally { ta.setAttribute('readonly', '') }
}

function applyScale() {
  if (!rfb) return;
  rfb.scaleViewport = scaleMode === 'fit';
  rfb.clipViewport = scaleMode !== 'fit';
  rfb.dragViewport = scaleMode !== 'fit'; // 1:1 时单指拖动平移画面，轻点仍是点击
  rfb.viewOnly = viewOnly;
  document.querySelector('[data-act=fit]').classList.toggle('on', scaleMode === 'fit');
  document.querySelector('[data-act=native]').classList.toggle('on', scaleMode !== 'fit');
  document.querySelector('[data-act=viewonly]').classList.toggle('on', viewOnly);
}

function connect() {
  clearTimeout(retryTimer);
  if (rfb) { try { rfb.disconnect(); } catch {} rfb = null; }
  [...screenEl.children].forEach((c) => { if (c !== statusEl) c.remove(); });
  setStatus('正在连接服务器上的浏览器画面…\nConnecting to the server browser…');
  const wsUrl = (location.protocol === 'https:' ? 'wss://' : 'ws://') + location.host + '/websockify';
  const pw = localStorage.getItem('dsh.vncpw');
  try {
    rfb = new RFB(screenEl, wsUrl, { shared: true, credentials: pw ? { password: pw } : undefined, wsProtocols: ['binary'] });
  } catch (e) { setStatus('无法连接：' + e.message, true); return; }
  rfb.qualityLevel = +(qs.get('quality') || 6);
  rfb.compressionLevel = +(qs.get('compression') || 2);
  rfb.showDotCursor = true;
  rfb.focusOnClick = false; // 不抢手机软键盘
  applyScale();
  rfb.addEventListener('connect', () => { setStatus(''); retryDelay = 1000; refreshTabs(); });
  rfb.addEventListener('disconnect', (e) => {
    const clean = e.detail && e.detail.clean;
    setStatus((clean ? '连接已断开' : '连接失败（VNC 服务没有响应？）') + `，${Math.round(retryDelay / 1000)} 秒后重试…\n` +
      (clean ? 'Disconnected' : 'Connection failed (is the VNC service up?)') + ', retrying…', !clean);
    retryTimer = setTimeout(connect, retryDelay); retryDelay = Math.min(retryDelay * 2, 15000);
  });
  rfb.addEventListener('credentialsrequired', () => {
    const p = prompt('VNC 密码 / VNC password');
    if (p == null) { setStatus('需要 VNC 密码 / VNC password required', true); return; }
    localStorage.setItem('dsh.vncpw', p); rfb.sendCredentials({ password: p });
  });
  rfb.addEventListener('securityfailure', () => { localStorage.removeItem('dsh.vncpw'); toast('VNC 密码错误 / Wrong VNC password'); });
  rfb.addEventListener('clipboard', (e) => {
    const text = e.detail.text || ''; if (!text) return;
    $('clip-text').value = text; $('clip').classList.remove('hidden');
  });
}

// —— 地址栏 / 标签页 ——
let lastTabs = [];
async function refreshTabs() {
  try {
    const { tabs } = await api('/api/tabs');
    lastTabs = tabs;
    const u = $('url');
    if (document.activeElement !== u && tabs[0]) u.value = tabs[0].url === 'about:blank' ? '' : tabs[0].url;
    document.title = (tabs[0] && tabs[0].title ? tabs[0].title + ' · ' : '') + 'DSH 服务器浏览器';
    $('b-tabs').textContent = tabs.length > 1 ? String(tabs.length) : '▣';
  } catch {}
}
setInterval(() => { if (!document.hidden) refreshTabs(); }, 3000);

function renderTabs() {
  const box = $('tabs'); box.innerHTML = '';
  lastTabs.forEach((t, i) => {
    const row = document.createElement('div'); row.className = 'tab';
    const b = document.createElement('button'); b.className = 't'; b.textContent = (i === 0 ? '● ' : '') + (t.title || t.url || '(空白页)');
    b.onclick = async () => { await act(() => api('/api/tab', { action: 'activate', id: t.id })); box.classList.add('hidden'); };
    const x = document.createElement('button'); x.className = 'x'; x.textContent = '✕';
    x.onclick = async () => { await act(() => api('/api/tab', { action: 'close', id: t.id })); renderTabs(); };
    row.append(b, x); box.append(row);
  });
  const n = document.createElement('button'); n.textContent = '＋ 新标签页 / New tab';
  n.onclick = async () => { await act(() => api('/api/tab', { action: 'new' })); box.classList.add('hidden'); };
  box.append(n);
}
async function act(fn, ok) {
  try { const r = await fn(); if (ok) toast(ok); setTimeout(refreshTabs, 600); return r; }
  catch (e) { toast('失败 / Failed: ' + e.message, 4000); }
}

$('f-url').addEventListener('submit', (e) => {
  e.preventDefault(); const u = $('url'); u.blur();
  if (u.value.trim()) act(() => api('/api/navigate', { url: u.value.trim() }));
});
$('b-back').onclick = () => act(() => api('/api/history', { action: 'back' }));
$('b-fwd').onclick = () => act(() => api('/api/history', { action: 'forward' }));
$('b-reload').onclick = () => act(() => api('/api/history', { action: 'reload' }));
$('b-tabs').onclick = async () => { $('more').classList.add('hidden'); await refreshTabs(); renderTabs(); $('tabs').classList.toggle('hidden'); };
$('b-more').onclick = async () => {
  $('tabs').classList.add('hidden'); $('more').classList.toggle('hidden');
  try { const s = await api('/api/status'); $('info').textContent = `${s.cdp.browser || ''}\n${s.resolution || ''}${s.scale ? ' @' + s.scale + 'x' : ''} · DISPLAY ${s.display}\nVNC ${s.vnc.up ? '✓' : '✗'}  CDP ${s.cdp.up ? '✓' : '✗'}  MCP ${s.mcp.up ? '✓' : '✗'}` + (s.proxy.port ? `  Proxy ${s.proxy.up ? '✓' : '✗'}` : '') + `\nv${s.version}`; } catch {}
};
$('more').addEventListener('click', async (e) => {
  const a = e.target.dataset.act; if (!a) return;
  if (a === 'fit' || a === 'native') { scaleMode = a; localStorage.setItem('dsh.scale', a); applyScale(); }
  else if (a === 'viewonly') { viewOnly = !viewOnly; applyScale(); toast(viewOnly ? '只看模式 / View only' : '可以操作 / Interactive'); }
  else if (a === 'copysel') { const r = await act(() => api('/api/selection')); if (r) { if (r.text) { copyToPhone(r.text); toast('已复制 / Copied'); } else toast('网页里没有选中的文字 / Nothing selected'); } }
  else if (a === 'newtab') act(() => api('/api/tab', { action: 'new' }));
  else if (a === 'ctrlv' || a === 'ctrla') { if (rfb) { rfb.sendKey(KeyTable.XK_Control_L, 'ControlLeft', true); rfb.sendKey(a === 'ctrlv' ? KeyTable.XK_v : KeyTable.XK_a, a === 'ctrlv' ? 'KeyV' : 'KeyA'); rfb.sendKey(KeyTable.XK_Control_L, 'ControlLeft', false); } }
  else if (a === 'reconnect') { retryDelay = 1000; connect(); }
  $('more').classList.add('hidden');
});
screenEl.addEventListener('pointerdown', () => { $('tabs').classList.add('hidden'); $('more').classList.add('hidden'); });

// —— 文字输入：经 CDP Input.insertText（中文/表情都行，不依赖 VNC 键位）——
$('f-type').addEventListener('submit', (e) => {
  e.preventDefault(); const t = $('text'); const v = t.value; if (!v) return;
  act(async () => { await api('/api/type', { text: v }); t.value = ''; });
});
$('keys').addEventListener('click', (e) => {
  const k = e.target.dataset.key; if (!k) return;
  const t = $('text');
  if (t.value && k === 'Enter') { // 有未发送文字时：先发文字再回车
    const v = t.value; act(async () => { await api('/api/type', { text: v }); t.value = ''; await api('/api/key', { key: 'Enter' }); });
  } else act(() => api('/api/key', { key: k }));
});
$('b-paste').onclick = async () => {
  try {
    const txt = window.DshApp && window.DshApp.paste ? window.DshApp.paste() : await navigator.clipboard.readText();
    if (txt) { $('text').value += txt; toast('已粘贴到输入框，点「发送」/ Pasted, tap Send'); return; }
  } catch {}
  $('text').focus(); toast('长按输入框粘贴，再点「发送」/ Long-press to paste, then Send', 3500);
};
$('clip-close').onclick = () => $('clip').classList.add('hidden');
$('clip-copy').onclick = () => { copyToPhone($('clip-text').value); toast('已复制 / Copied'); $('clip').classList.add('hidden'); };
document.addEventListener('visibilitychange', () => { if (!document.hidden && (!rfb || rfb._rfbConnectionState === 'disconnected')) connect(); });

connect();
