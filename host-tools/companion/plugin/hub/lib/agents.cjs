'use strict';
// Agent 管理 + 多 Agent 协作群（dsh-mobile-companion 1.0.8 起）。纯 Node，零依赖。
//
// Agent：
//   内置：扫描 PATH 找 claude / codex / gemini / qwen / opencode / pi / dsh，`--version` 取版本。
//   自定义：type=cli（命令模板，{prompt} 作参数，模板里没有 {prompt} 时走 stdin）或 type=openai（OpenAI 兼容 Chat Completions）。
//   秘密（自定义 agent 的 apiKey、标为 secret 的环境变量）存加密库（vault.secret / setSecret），接口只回 hasValue。
// 协作群：
//   split   「分工做」：lead 把目标拆成 N 份（N = 成员数）→ 各成员各做一份 → lead 汇总。
//   parallel「各想各的」：每个成员独立回答同一目标（互相看不到）→ lead 合成一个结论。
//   权限：auto 直接以可写参数运行；readonly 只给只读参数；ask 先以只读参数跑出「打算怎么改」→ 审批项 →
//         批准后以可写参数执行该方案，拒绝则保留只读结果。
//   每个子进程独立进程组（detached），超时 / 取消时杀整个进程组；输出有上限。
const fs = require('fs');
const os = require('os');
const path = require('path');
const crypto = require('crypto');
const { spawn } = require('child_process');

const PERMS = ['auto', 'ask', 'readonly'];
const MODES = ['split', 'parallel'];
const MAX_MEMBERS = 8;
const TERMINAL = new Set(['done', 'failed', 'cancelled']);

// 内置 agent：args(prompt, perm) 返回命令行参数（perm 只会是 auto 或 readonly）。
const BUILTINS = [
  { id: 'claude', name: 'Claude Code', bin: 'claude', icon: 'claude',
    args: (p, perm) => ['-p', p, '--output-format', 'text', '--permission-mode', perm === 'auto' ? 'acceptEdits' : 'plan'] },
  { id: 'codex', name: 'Codex CLI', bin: 'codex', icon: 'codex',
    args: (p, perm) => ['exec', '--skip-git-repo-check', ...(perm === 'auto' ? ['--full-auto'] : ['--sandbox', 'read-only']), p] },
  { id: 'gemini', name: 'Gemini CLI', bin: 'gemini', icon: 'gemini',
    args: (p, perm) => ['-p', p, '--approval-mode', perm === 'auto' ? 'auto_edit' : 'default'] },
  { id: 'qwen', name: 'Qwen Code', bin: 'qwen', icon: 'qwen',
    args: (p, perm) => ['-p', p, '--approval-mode', perm === 'auto' ? 'auto-edit' : 'plan'] },
  { id: 'opencode', name: 'OpenCode', bin: 'opencode', icon: 'opencode',
    args: (p, perm) => ['run', ...(perm === 'auto' ? [] : ['--agent', 'plan']), p] },
  { id: 'pi', name: 'Pi', bin: 'pi', icon: 'pi',
    args: (p, perm) => ['-p', ...(perm === 'auto' ? [] : ['--tools', 'read,grep,find,ls']), p] },
  { id: 'dsh', name: 'DSH', bin: 'dsh', icon: 'dsh',
    args: (p, perm) => ['headless', '--permission-mode', perm === 'auto' ? 'workspace-write' : 'read-only', '--approval-policy', 'never', p] },
];
const BUILTIN_IDS = new Set(BUILTINS.map((b) => b.id));

function writeAtomic(file, s) { const t = file + '.tmp-' + process.pid; fs.writeFileSync(t, s, { mode: 0o600 }); fs.renameSync(t, file); }
function readJsonFile(f, d) { try { return JSON.parse(fs.readFileSync(f, 'utf8')); } catch (_) { return d; } }
function err(status, message, code) { return Object.assign(new Error(message), { status, code: code || undefined }); }
function rid(prefix) { return prefix + crypto.randomBytes(6).toString('hex'); }
function expandHome(p) { p = String(p || '').trim(); return p === '~' ? os.homedir() : p.startsWith('~/') ? path.join(os.homedir(), p.slice(2)) : p; }

/** 类 shell 的模板分词：支持单 / 双引号与反斜杠转义，不做变量展开、不经 shell。 */
function splitCommand(s) {
  const out = []; let cur = ''; let q = null; let any = false;
  for (let i = 0; i < s.length; i++) {
    const c = s[i];
    if (q) { if (c === q) q = null; else if (c === '\\' && q === '"' && i + 1 < s.length) cur += s[++i]; else cur += c; continue; }
    if (c === '"' || c === "'") { q = c; any = true; continue; }
    if (c === '\\' && i + 1 < s.length) { cur += s[++i]; any = true; continue; }
    if (/\s/.test(c)) { if (cur || any) { out.push(cur); cur = ''; any = false; } continue; }
    cur += c; any = true;
  }
  if (q) throw err(400, '命令模板引号不配对 / unbalanced quotes in command template');
  if (cur || any) out.push(cur);
  return out;
}

function extraPathDirs() {
  const h = os.homedir();
  const dirs = [path.join(h, '.local/bin'), path.join(h, '.npm-global/bin'), path.join(h, '.bun/bin'), path.join(h, '.opencode/bin'),
    path.join(h, '.cargo/bin'), path.join(h, 'bin'), path.join(h, '.volta/bin'), path.join(h, '.local/share/pnpm'), '/usr/local/bin', '/usr/bin', '/bin', '/opt/homebrew/bin', '/snap/bin'];
  try { // nvm：所有已装版本的 bin（新版本优先）
    const base = path.join(h, '.nvm/versions/node');
    for (const v of fs.readdirSync(base).sort().reverse()) dirs.push(path.join(base, v, 'bin'));
  } catch (_) {}
  return dirs;
}

function searchPath(extra) { return [...new Set([...(extra || []), ...String(process.env.PATH || '').split(':').filter(Boolean), ...extraPathDirs()])]; }

function which(bin, dirs) {
  if (bin.includes('/')) { try { fs.accessSync(bin, fs.constants.X_OK); return fs.statSync(bin).isFile() ? bin : null; } catch (_) { return null; } }
  for (const d of dirs) { const f = path.join(d, bin); try { fs.accessSync(f, fs.constants.X_OK); if (fs.statSync(f).isFile()) return f; } catch (_) {} }
  return null;
}

function parseVersion(s) {
  const m = String(s || '').match(/\bv?(\d+\.\d+(?:\.\d+)?(?:[-+][0-9A-Za-z.-]+)?)/);
  return m ? m[1] : '';
}

/** 杀整个进程组（spawn 时 detached:true，pid 即组长）。 */
function killTree(child, sig = 'SIGTERM') {
  if (!child || child.exitCode != null || child.signalCode != null) return;
  try { process.kill(-child.pid, sig); } catch (_) { try { child.kill(sig); } catch (_) {} }
}

/**
 * 跑一个命令：返回 { ok, code, signal, stdout, stderr, ms, truncated, timedOut, cancelled }。
 * onData(chunk) 收到 stdout 增量；signal 是 AbortSignal（取消）。
 */
function runProcess(file, args, { cwd, env, stdin, timeoutMs = 600000, maxOutput = 256 * 1024, onData, signal } = {}) {
  return new Promise((resolve) => {
    const t0 = Date.now();
    let out = '', errOut = '', truncated = false, timedOut = false, cancelled = false, done = false;
    let child;
    try { child = spawn(file, args, { cwd, env, detached: true, stdio: ['pipe', 'pipe', 'pipe'] }); }
    catch (e) { return resolve({ ok: false, code: -1, stdout: '', stderr: String(e.message || e), ms: 0, error: String(e.message || e) }); }
    const finish = (r) => { if (done) return; done = true; clearTimeout(timer); clearTimeout(hardTimer); if (signal) signal.removeEventListener('abort', onAbort); resolve({ ms: Date.now() - t0, truncated, timedOut, cancelled, stdout: out, stderr: errOut, ...r }); };
    let hardTimer = null;
    const stop = () => { killTree(child, 'SIGTERM'); hardTimer = setTimeout(() => killTree(child, 'SIGKILL'), 3000); };
    const timer = setTimeout(() => { timedOut = true; stop(); }, timeoutMs);
    const onAbort = () => { cancelled = true; stop(); };
    if (signal) { if (signal.aborted) onAbort(); else signal.addEventListener('abort', onAbort); }
    child.stdout.setEncoding('utf8'); child.stderr.setEncoding('utf8');
    child.stdout.on('data', (c) => {
      if (out.length < maxOutput) { const take = c.slice(0, maxOutput - out.length); out += take; if (take.length < c.length) truncated = true; if (onData && take) onData(take); } else truncated = true;
    });
    child.stderr.on('data', (c) => { errOut = (errOut + c).slice(-32 * 1024); });
    child.on('error', (e) => finish({ ok: false, code: -1, error: e.code === 'ENOENT' ? `找不到命令 / command not found: ${file}` : String(e.message || e) }));
    child.on('close', (code, sig) => finish({ ok: code === 0 && !timedOut && !cancelled, code, signal: sig || null }));
    child.stdin.on('error', () => {});
    if (stdin != null) child.stdin.end(stdin); else child.stdin.end();
  });
}

function createAgents(opts = {}) {
  const o = { maxOutput: 256 * 1024, defaultTimeoutSec: 1800, approvalTimeoutMs: 30 * 60 * 1000, log: () => {} };
  for (const [k, v] of Object.entries(opts)) if (v !== undefined && v !== null && v !== '') o[k] = v;
  if (!o.dataDir) throw new Error('agents: dataDir 未设置');
  const vault = o.vault; // { secret(k), setSecret(k, v) }
  fs.mkdirSync(o.dataDir, { recursive: true, mode: 0o700 });
  const stateFile = path.join(o.dataDir, 'agents.json');
  const groupsDir = path.join(o.dataDir, 'groups');
  fs.mkdirSync(groupsDir, { recursive: true, mode: 0o700 });
  const state = readJsonFile(stateFile, {});
  state.custom ||= {}; state.overrides ||= {}; state.scan ||= null;
  const saveState = () => writeAtomic(stateFile, JSON.stringify(state, null, 1));

  // ---------- 扫描 ----------
  let scanning = null;
  async function scan() {
    if (scanning) return scanning;
    scanning = (async () => {
      const dirs = searchPath(o.extraPath);
      const results = {};
      await Promise.all(BUILTINS.map(async (b) => {
        let file = which(b.bin, dirs); let viaNode = null;
        if (b.id === 'dsh' && o.dshBin) { viaNode = o.dshBin; file = process.execPath; } // 插件形态：宿主自己的 bin.js
        if (!file) { results[b.id] = { available: false, path: '', version: '', error: 'not-found' }; return; }
        const r = await runProcess(file, [...(viaNode ? [viaNode] : []), '--version'], { timeoutMs: 15000, maxOutput: 4096, env: agentEnv(file), cwd: os.homedir() });
        const v = parseVersion(r.stdout) || parseVersion(r.stderr);
        results[b.id] = { available: r.code === 0 || !!v, path: viaNode || file, node: viaNode ? process.execPath : undefined, version: v, error: r.code === 0 || v ? '' : (r.error || (r.stderr || '').trim().split('\n').pop() || `exit ${r.code}`).slice(0, 200) };
      }));
      state.scan = { at: Date.now(), results };
      saveState();
      return state.scan;
    })().finally(() => { scanning = null; });
    return scanning;
  }

  function agentEnv(file, extra) {
    const dirs = searchPath(o.extraPath);
    const env = { ...process.env, PATH: [...new Set([path.dirname(file), ...dirs])].join(':'), NO_COLOR: '1', FORCE_COLOR: '0', TERM: 'dumb', CI: '1' };
    delete env.COMPANION_AGENTS_SECRET; delete env.AGENTS_SECRET; delete env.TERMINAL_SECRET;
    return { ...env, ...(extra || {}) };
  }

  // ---------- 列表 / 视图 ----------
  function builtinView(b) {
    const s = state.scan?.results?.[b.id] || { available: false, path: '', version: '', error: state.scan ? 'not-found' : 'not-scanned' };
    const ov = state.overrides[b.id] || {};
    return {
      id: b.id, name: b.name, kind: 'builtin', type: 'cli', icon: b.icon, command: b.bin, path: s.path || '', version: s.version || '',
      available: !!s.available, enabled: ov.enabled != null ? !!ov.enabled && !!s.available : !!s.available,
      defaultPermission: PERMS.includes(ov.defaultPermission) ? ov.defaultPermission : 'ask', location: 'local', error: s.error || '',
      permissions: PERMS,
    };
  }
  function customView(c) {
    const base = { id: c.id, name: c.name, kind: 'custom', type: c.type, icon: c.icon || '', enabled: c.enabled !== false, location: c.type === 'openai' ? 'remote' : 'local', createdAt: c.createdAt || 0, updatedAt: c.updatedAt || 0 };
    if (c.type === 'openai') {
      const hasKey = !!(vault && vault.secret(`agent:${c.id}:apiKey`));
      return { ...base, baseUrl: c.baseUrl, model: c.model, systemPrompt: c.systemPrompt || '', hasApiKey: hasKey, timeoutSec: c.timeoutSec || 300,
        version: c.model, available: !!(c.baseUrl && c.model), defaultPermission: 'readonly', permissions: ['readonly'], error: '' };
    }
    let argv0 = ''; try { argv0 = splitCommand(c.template)[0] || ''; } catch (_) {}
    const file = argv0 ? which(expandHome(argv0), searchPath(o.extraPath)) : null;
    return { ...base, template: c.template, cwd: c.cwd || '', timeoutSec: c.timeoutSec || o.defaultTimeoutSec,
      permissionArgs: { auto: c.permissionArgs?.auto || '', readonly: c.permissionArgs?.readonly || '' },
      env: (c.env || []).map((e) => e.secret ? { key: e.key, secret: true, hasValue: !!(vault && vault.secret(`agent:${c.id}:env:${e.key}`)) } : { key: e.key, secret: false, value: e.value || '' }),
      command: argv0, path: file || '', version: '', available: !!file, defaultPermission: PERMS.includes(c.defaultPermission) ? c.defaultPermission : 'ask', permissions: PERMS,
      error: file ? '' : 'not-found' };
  }
  function all() { return [...BUILTINS.map(builtinView), ...Object.values(state.custom).sort((a, b) => (a.createdAt || 0) - (b.createdAt || 0)).map(customView)]; }
  function get(id) { return all().find((a) => a.id === id) || null; }

  async function list() { if (!state.scan) await scan(); return { items: all(), scannedAt: state.scan?.at || 0, permissions: PERMS }; }

  // ---------- 增改删 ----------
  function upsert(b) {
    const id0 = String(b.id || '').trim();
    if (id0 && BUILTIN_IDS.has(id0)) { // 内置：只能改启用与默认权限
      const ov = state.overrides[id0] ||= {};
      if (b.enabled != null) ov.enabled = !!b.enabled;
      if (b.defaultPermission != null) { if (!PERMS.includes(b.defaultPermission)) throw err(400, 'defaultPermission 只能是 auto / ask / readonly'); ov.defaultPermission = b.defaultPermission; }
      saveState(); return builtinView(BUILTINS.find((x) => x.id === id0));
    }
    const prev = id0 ? state.custom[id0] : null;
    if (id0 && !prev) throw err(404, '没有这个 agent / no such agent: ' + id0);
    const type = prev ? prev.type : String(b.type || 'cli');
    if (!['cli', 'openai'].includes(type)) throw err(400, 'type 只能是 cli 或 openai');
    const id = prev ? prev.id : 'c_' + crypto.randomBytes(5).toString('hex');
    const name = String(b.name ?? prev?.name ?? '').trim().slice(0, 60);
    if (!name) throw err(400, 'name 不能为空');
    const rec = { ...(prev || {}), id, type, name, icon: String(b.icon ?? prev?.icon ?? '').slice(0, 40), enabled: b.enabled != null ? !!b.enabled : (prev ? prev.enabled !== false : true), createdAt: prev?.createdAt || Date.now(), updatedAt: Date.now() };
    const timeout = b.timeoutSec != null ? Math.max(10, Math.min(24 * 3600, +b.timeoutSec || 0)) : prev?.timeoutSec;
    if (timeout) rec.timeoutSec = timeout;
    if (type === 'cli') {
      rec.template = String(b.template ?? prev?.template ?? '').trim();
      if (!rec.template) throw err(400, 'template（命令模板）不能为空，如 mycli -p {prompt}');
      splitCommand(rec.template);
      rec.cwd = String(b.cwd ?? prev?.cwd ?? '').trim();
      if (b.defaultPermission != null) { if (!PERMS.includes(b.defaultPermission)) throw err(400, 'defaultPermission 只能是 auto / ask / readonly'); rec.defaultPermission = b.defaultPermission; }
      if (b.permissionArgs) rec.permissionArgs = { auto: String(b.permissionArgs.auto || ''), readonly: String(b.permissionArgs.readonly || '') };
      if (Array.isArray(b.env)) {
        const keep = [];
        for (const e of b.env) {
          const key = String(e.key || '').trim();
          if (!/^[A-Za-z_][A-Za-z0-9_]*$/.test(key)) throw err(400, '环境变量名不合法: ' + key);
          if (e.secret) {
            if (e.value != null && e.value !== '') vault?.setSecret(`agent:${id}:env:${key}`, String(e.value));
            keep.push({ key, secret: true });
          } else keep.push({ key, secret: false, value: String(e.value ?? '') });
        }
        for (const old of prev?.env || []) if (old.secret && !keep.some((k) => k.key === old.key && k.secret)) vault?.setSecret(`agent:${id}:env:${old.key}`, null);
        rec.env = keep;
      }
    } else {
      rec.baseUrl = String(b.baseUrl ?? prev?.baseUrl ?? '').trim().replace(/\/+$/, '');
      rec.model = String(b.model ?? prev?.model ?? '').trim();
      rec.systemPrompt = String(b.systemPrompt ?? prev?.systemPrompt ?? '').slice(0, 4000);
      if (!/^https?:\/\//.test(rec.baseUrl)) throw err(400, 'baseUrl 需要以 http:// 或 https:// 开头');
      if (!rec.model) throw err(400, 'model 不能为空');
      if (b.apiKey != null && b.apiKey !== '') { if (!vault) throw err(500, '没有加密库，不能保存 apiKey'); vault.setSecret(`agent:${id}:apiKey`, String(b.apiKey)); }
      if (b.clearApiKey) vault?.setSecret(`agent:${id}:apiKey`, null);
    }
    state.custom[id] = rec; saveState();
    return customView(rec);
  }
  function remove(id) {
    if (BUILTIN_IDS.has(id)) throw err(400, '内置 agent 不能删除，可以停用 / built-in agents can only be disabled');
    const c = state.custom[id]; if (!c) return false;
    vault?.setSecret(`agent:${id}:apiKey`, null);
    for (const e of c.env || []) if (e.secret) vault?.setSecret(`agent:${id}:env:${e.key}`, null);
    delete state.custom[id]; saveState(); return true;
  }

  // ---------- 运行一个 agent ----------
  /** perm: auto | readonly（ask 由群逻辑拆成两次）。 */
  async function runAgent(id, prompt, { cwd, perm = 'readonly', signal, onData, timeoutMs } = {}) {
    const a = get(id);
    if (!a) return { ok: false, error: '没有这个 agent / no such agent: ' + id, ms: 0, stdout: '' };
    const dir = cwd || a.cwd || os.homedir();
    if (a.kind === 'builtin') {
      if (!a.available) return { ok: false, error: `${a.name} 不可用（服务器上没找到 ${a.command} 命令）`, ms: 0, stdout: '' };
      const b = BUILTINS.find((x) => x.id === id);
      const s = state.scan.results[id];
      const file = s.node || s.path; const pre = s.node ? [s.path] : [];
      return runProcess(file, [...pre, ...b.args(prompt, perm)], { cwd: dir, env: agentEnv(file), timeoutMs: timeoutMs || o.defaultTimeoutSec * 1000, maxOutput: o.maxOutput, onData, signal });
    }
    const c = state.custom[id];
    if (c.type === 'openai') return runOpenAI(c, prompt, { signal, onData, timeoutMs: timeoutMs || (c.timeoutSec || 300) * 1000 });
    const parts = splitCommand(c.template);
    const hasPrompt = parts.some((p) => p.includes('{prompt}'));
    let argv = parts.map((p) => p.split('{prompt}').join(prompt).split('{cwd}').join(dir));
    const extra = perm === 'auto' ? c.permissionArgs?.auto : c.permissionArgs?.readonly;
    if (extra) argv = [...argv, ...splitCommand(extra)];
    const file = which(expandHome(argv[0]), searchPath(o.extraPath)) || expandHome(argv[0]);
    const env = {};
    for (const e of c.env || []) env[e.key] = e.secret ? (vault?.secret(`agent:${id}:env:${e.key}`) || '') : (e.value || '');
    return runProcess(file, argv.slice(1), { cwd: dir, env: agentEnv(file, env), stdin: hasPrompt ? null : prompt, timeoutMs: timeoutMs || (c.timeoutSec || o.defaultTimeoutSec) * 1000, maxOutput: o.maxOutput, onData, signal });
  }

  async function runOpenAI(c, prompt, { signal, onData, timeoutMs }) {
    const t0 = Date.now();
    const ac = new AbortController(); const timer = setTimeout(() => ac.abort(), timeoutMs);
    const onAbort = () => ac.abort(); if (signal) signal.addEventListener('abort', onAbort);
    try {
      const url = /\/chat\/completions$/.test(c.baseUrl) ? c.baseUrl : c.baseUrl + '/chat/completions';
      const key = vault?.secret(`agent:${c.id}:apiKey`) || '';
      const messages = [...(c.systemPrompt ? [{ role: 'system', content: c.systemPrompt }] : []), { role: 'user', content: prompt }];
      const r = await fetch(url, { method: 'POST', signal: ac.signal, headers: { 'content-type': 'application/json', ...(key ? { authorization: 'Bearer ' + key } : {}) }, body: JSON.stringify({ model: c.model, messages, stream: false }) });
      const text = await r.text();
      let j = null; try { j = JSON.parse(text); } catch (_) {}
      if (!r.ok) return { ok: false, code: r.status, ms: Date.now() - t0, stdout: '', error: `HTTP ${r.status}: ` + String(j?.error?.message || j?.message || text).slice(0, 300) };
      const content = String(j?.choices?.[0]?.message?.content ?? '');
      const out = content.slice(0, o.maxOutput);
      if (onData && out) onData(out);
      return { ok: true, code: 0, ms: Date.now() - t0, stdout: out, truncated: content.length > out.length };
    } catch (e) {
      const cancelled = !!signal?.aborted;
      return { ok: false, code: -1, ms: Date.now() - t0, stdout: '', cancelled, timedOut: !cancelled && ac.signal.aborted, error: cancelled ? 'cancelled' : ac.signal.aborted ? '超时 / timeout' : String(e.cause?.message || e.message || e) };
    } finally { clearTimeout(timer); if (signal) signal.removeEventListener('abort', onAbort); }
  }

  function resultError(r) {
    if (r.ok) return '';
    if (r.cancelled) return '已取消 / cancelled';
    if (r.timedOut) return '超时 / timeout';
    return r.error || ((r.stderr || '').trim().split('\n').slice(-3).join('\n').slice(0, 600)) || `exit ${r.code}`;
  }

  async function test(id, b = {}) {
    const a = get(id); if (!a) throw err(404, '没有这个 agent / no such agent');
    const r = await runAgent(id, String(b.prompt || 'Reply with one short sentence: hello.'), { perm: 'readonly', timeoutMs: Math.min(+(b.timeoutSec || 120), 600) * 1000, cwd: b.cwd ? expandHome(b.cwd) : undefined });
    return { ok: !!r.ok, ms: r.ms || 0, output: (r.stdout || '').trim().slice(0, 2000), error: resultError(r), exitCode: r.code ?? null };
  }

  // ---------- 协作群 ----------
  const groups = new Map(); // id -> { g, events[], listeners:Set, aborts:Set, approvals: Map(id -> resolve), saveTimer }
  for (const f of fs.readdirSync(groupsDir).filter((x) => x.endsWith('.json'))) {
    const g = readJsonFile(path.join(groupsDir, f), null); if (!g || !g.id) continue;
    if (!TERMINAL.has(g.status)) { // 上次没跑完（服务重启）
      g.status = 'failed'; g.error = g.error || '扩展包重启，任务中断 / companion restarted';
      for (const m of g.members) if (!TERMINAL.has(m.status)) { m.status = 'failed'; m.error = m.error || 'interrupted'; }
      for (const a of g.approvals || []) if (a.status === 'pending') a.status = 'expired';
      if (g.conclusion && !TERMINAL.has(g.conclusion.status)) g.conclusion.status = 'failed';
    }
    groups.set(g.id, { g, events: [], listeners: new Set(), aborts: new Set(), approvals: new Map() });
  }

  function persist(st, now) {
    const write = () => { st.saveTimer = null; try { writeAtomic(path.join(groupsDir, st.g.id + '.json'), JSON.stringify(st.g)); } catch (e) { o.log('group save failed', e.message); } };
    if (now) { if (st.saveTimer) clearTimeout(st.saveTimer); write(); }
    else if (!st.saveTimer) st.saveTimer = setTimeout(write, 400);
  }
  function emit(st, type, data = {}) {
    const g = st.g; g.seq = (g.seq || 0) + 1; g.updatedAt = Date.now();
    const ev = { seq: g.seq, at: g.updatedAt, type, ...data };
    st.events.push(ev); if (st.events.length > 3000) st.events.splice(0, st.events.length - 3000);
    for (const l of st.listeners) { try { l(ev); } catch (_) {} }
    persist(st, TERMINAL.has(g.status) && type === 'group.status');
  }
  function setGroupStatus(st, status, extra = {}) { Object.assign(st.g, extra); st.g.status = status; if (TERMINAL.has(status)) st.g.finishedAt = Date.now(); emit(st, 'group.status', { status, error: st.g.error || '' }); }
  function setPhase(st, phase) { st.g.phase = phase; emit(st, 'group.phase', { phase }); }
  function setMember(st, m, patch) { Object.assign(m, patch); emit(st, 'member.status', { memberId: m.id, status: m.status, phase: m.phase || '', error: m.error || '', ms: m.ms || 0 }); }
  function pruneGroups() {
    const done = [...groups.values()].filter((s) => TERMINAL.has(s.g.status)).sort((a, b) => b.g.createdAt - a.g.createdAt);
    for (const s of done.slice(50)) { groups.delete(s.g.id); try { fs.unlinkSync(path.join(groupsDir, s.g.id + '.json')); } catch (_) {} }
  }

  function summary(g) {
    return { id: g.id, goal: g.goal, mode: g.mode, status: g.status, phase: g.phase || '', leadName: g.leadName || '', cwd: g.cwd, leadAgentId: g.leadAgentId, createdAt: g.createdAt, updatedAt: g.updatedAt, finishedAt: g.finishedAt || 0,
      pendingApprovals: (g.approvals || []).filter((a) => a.status === 'pending').length,
      members: g.members.map((m) => ({ id: m.id, agentId: m.agentId, name: m.name, status: m.status, permission: m.permission })) };
  }

  function createGroup(b) {
    const goal = String(b.goal || '').trim();
    if (!goal) throw err(400, 'goal（目标）不能为空');
    if (goal.length > 20000) throw err(400, 'goal 太长（>20000 字）');
    const mode = String(b.mode || 'parallel');
    if (!MODES.includes(mode)) throw err(400, 'mode 只能是 split 或 parallel');
    const ms = Array.isArray(b.members) ? b.members : [];
    if (!ms.length) throw err(400, '至少选一个成员 / pick at least one member');
    if (ms.length > MAX_MEMBERS) throw err(400, `成员最多 ${MAX_MEMBERS} 个`);
    const seen = new Set();
    const members = ms.map((x, i) => {
      const a = get(String(x.agentId || ''));
      if (!a) throw err(400, '没有这个 agent: ' + x.agentId);
      if (!a.available) throw err(400, `${a.name} 不可用（服务器上没找到命令）`);
      if (!a.enabled) throw err(400, `${a.name} 已停用`);
      if (seen.has(a.id)) throw err(400, '成员重复: ' + a.id); seen.add(a.id);
      let perm = x.permission || a.defaultPermission;
      if (!PERMS.includes(perm)) throw err(400, 'permission 只能是 auto / ask / readonly');
      if (a.type === 'openai') perm = 'readonly';
      return { id: 'm' + (i + 1), agentId: a.id, name: a.name, type: a.type, permission: perm, task: '', status: 'queued', phase: '', output: '', planOutput: '', error: '', approval: '', startedAt: 0, finishedAt: 0, ms: 0, truncated: false };
    });
    const leadId = String(b.leadAgentId || members[0].agentId);
    const lead = get(leadId);
    if (!lead || !lead.available) throw err(400, '汇总者（lead）不可用: ' + leadId);
    let cwd = expandHome(b.cwd || '') || os.homedir();
    if (!path.isAbsolute(cwd)) cwd = path.resolve(os.homedir(), cwd);
    try { if (!fs.statSync(cwd).isDirectory()) throw new Error(); fs.accessSync(cwd, fs.constants.R_OK | fs.constants.X_OK); }
    catch (_) { throw err(400, `工作目录不存在或没有权限 / cwd not accessible: ${cwd}`); }
    const g = { id: rid('g_'), goal, mode, cwd, leadAgentId: lead.id, leadName: lead.name, status: 'queued', phase: 'queued', createdAt: Date.now(), updatedAt: Date.now(), finishedAt: 0, members, approvals: [],
      plan: mode === 'split' ? { status: 'queued', output: '', error: '', tasks: [] } : null,
      conclusion: { status: 'queued', agentId: lead.id, output: '', error: '' }, error: '', seq: 0 };
    const st = { g, events: [], listeners: new Set(), aborts: new Set(), approvals: new Map() };
    groups.set(g.id, st);
    emit(st, 'group.created', { status: g.status });
    persist(st, true);
    pruneGroups();
    runGroup(st).catch((e) => { if (!TERMINAL.has(st.g.status)) setGroupStatus(st, 'failed', { error: String(e.message || e) }); });
    return g;
  }

  const clip = (s, n) => (s.length > n ? s.slice(0, n) + `\n…（已截断 / truncated, ${s.length - n} chars more）` : s);

  async function runTracked(st, agentId, prompt, perm, onData) {
    const ac = new AbortController(); st.aborts.add(ac);
    try { return await runAgent(agentId, prompt, { cwd: st.g.cwd, perm, signal: ac.signal, onData }); }
    finally { st.aborts.delete(ac); }
  }

  function parsePlan(text, n) {
    const t = String(text || '');
    const tryJson = (s) => { try { const v = JSON.parse(s); return Array.isArray(v) ? v.map((x) => typeof x === 'string' ? x : (x && (x.task || x.subtask || x.description || x.title)) || JSON.stringify(x)).map((x) => String(x).trim()).filter(Boolean) : null; } catch (_) { return null; } };
    let arr = null;
    const fence = t.match(/```(?:json)?\s*([\s\S]*?)```/); if (fence) arr = tryJson(fence[1].trim());
    if (!arr) { const i = t.indexOf('['), j = t.lastIndexOf(']'); if (i >= 0 && j > i) arr = tryJson(t.slice(i, j + 1)); }
    if (!arr) {
      const items = []; let cur = null;
      for (const line of t.split('\n')) {
        const m = line.match(/^\s*(?:\d+\s*[.)、:：]|[-*•])\s+(.*)$/);
        if (m) { if (cur) items.push(cur); cur = m[1].trim(); } else if (cur && line.trim()) cur += ' ' + line.trim();
      }
      if (cur) items.push(cur);
      if (items.length) arr = items;
    }
    if (!arr || !arr.length) return null;
    if (arr.length > n) arr = [...arr.slice(0, n - 1), arr.slice(n - 1).join('\n')];
    while (arr.length < n) arr.push(null);
    return arr;
  }

  async function runGroup(st) {
    const g = st.g;
    setGroupStatus(st, 'running');
    if (g.mode === 'split') {
      setPhase(st, 'planning');
      g.plan.status = 'running'; emit(st, 'plan.status', { status: 'running' });
      const names = g.members.map((m, i) => `${i + 1}. ${m.name}`).join('\n');
      const prompt = `You are the lead of a team of ${g.members.length} AI agents working in the directory ${g.cwd}.\n` +
        `Split the goal below into exactly ${g.members.length} independent, non-overlapping subtasks, one for each member (in this order):\n${names}\n\n` +
        `Reply ONLY with a JSON array of ${g.members.length} strings (each string is one member's subtask, self-contained, in the same language as the goal). No prose, no code fences.\n` +
        `Do not modify any files.\n\nGoal:\n${g.goal}`;
      const r = await runTracked(st, g.leadAgentId, prompt, 'readonly');
      if (g.status === 'cancelled') return;
      g.plan.output = clip(r.stdout || '', 20000);
      const tasks = r.ok ? parsePlan(r.stdout, g.members.length) : null;
      g.plan.status = r.ok ? 'done' : 'failed'; g.plan.error = r.ok ? (tasks ? '' : 'lead 没给出可解析的拆分，改为每人领取完整目标的一部分 / plan not parseable') : resultError(r);
      g.members.forEach((m, i) => { m.task = (tasks && tasks[i]) || `Part ${i + 1} of ${g.members.length} of the overall goal — coordinate by focusing on a distinct aspect (you are ${m.name}).`; });
      g.plan.tasks = g.members.map((m) => m.task);
      emit(st, 'plan.status', { status: g.plan.status, error: g.plan.error, tasks: g.plan.tasks });
    }
    setPhase(st, 'working');
    await Promise.all(g.members.map((m, i) => runMember(st, m, i)));
    if (g.status === 'cancelled') return;
    const okMembers = g.members.filter((m) => m.status === 'done' && m.output.trim());
    if (!okMembers.length) { g.conclusion.status = 'failed'; g.conclusion.error = '所有成员都失败了 / all members failed'; emit(st, 'conclusion.status', { status: 'failed', error: g.conclusion.error }); return setGroupStatus(st, 'failed', { error: g.conclusion.error }); }
    // 汇总
    g.conclusion.status = 'running'; emit(st, 'conclusion.status', { status: 'running' });
    const parts = g.members.map((m) => `### ${m.name}${g.mode === 'split' ? `（subtask: ${m.task}）` : ''} — ${m.status}${m.approval === 'denied' ? ' (write access denied by user; read-only proposal)' : ''}\n${clip(m.output.trim() || m.error || '(no output)', 12000)}`).join('\n\n');
    const prompt = g.mode === 'split'
      ? `You are the lead. The team split the goal into subtasks and each member reported back. Combine their results into one final summary for the user: what was done, what remains, any problems. Do not modify any files. Answer in the same language as the goal.\n\nGoal:\n${g.goal}\n\nMember reports:\n\n${parts}`
      : `Several AI agents answered the same goal independently (they could not see each other). Synthesize ONE conclusion for the user: merge the strongest points, resolve contradictions, and briefly note where they disagree. Do not modify any files. Answer in the same language as the goal.\n\nGoal:\n${g.goal}\n\nAnswers:\n\n${parts}`;
    let acc = '';
    setPhase(st, 'synthesizing');
    const r = await runTracked(st, g.leadAgentId, prompt, 'readonly', (c) => { acc += c; if (g.conclusion.output.length < 200000) g.conclusion.output += c; emit(st, 'conclusion.output', { chunk: c }); });
    if (g.status === 'cancelled') return;
    g.conclusion.output = (r.stdout || acc || '').trim(); g.conclusion.ms = r.ms || 0;
    g.conclusion.status = r.ok ? 'done' : 'failed'; g.conclusion.error = resultError(r);
    emit(st, 'conclusion.status', { status: g.conclusion.status, error: g.conclusion.error });
    const anyFailed = g.members.some((m) => m.status === 'failed');
    setGroupStatus(st, r.ok ? 'done' : 'failed', { error: r.ok ? (anyFailed ? '部分成员失败 / some members failed' : '') : '汇总失败 / synthesis failed: ' + g.conclusion.error });
  }

  function memberPrompt(g, m, i) {
    if (g.mode === 'split') {
      const others = g.members.filter((x) => x !== m).map((x) => `- ${x.name}: ${x.task}`).join('\n');
      return `Overall goal:\n${g.goal}\n\nYou are ${m.name}, member ${i + 1} of ${g.members.length} in a team. Do ONLY your part:\n${m.task}\n\n` +
        (others ? `Other members are handling (don't do these):\n${others}\n\n` : '') + `Working directory: ${g.cwd}\nWhen finished, report concisely what you did and the result.`;
    }
    return `${g.goal}\n\n(Working directory: ${g.cwd}. Work independently and give your complete answer.)`;
  }

  async function runMember(st, m, i) {
    const g = st.g;
    if (g.status === 'cancelled') return;
    const base = memberPrompt(g, m, i);
    const onData = (c) => { if (m.output.length < 200000) m.output += c; emit(st, 'member.output', { memberId: m.id, chunk: c }); };
    setMember(st, m, { status: 'running', startedAt: Date.now(), output: '', phase: m.permission === 'ask' ? 'plan' : 'run' });
    let r;
    if (m.permission === 'ask') {
      const planPrompt = base + `\n\n[Approval required] Do NOT modify files or run commands that change anything yet. First describe exactly what you would change or run (files, commands, why). The user will approve or reject this plan.`;
      r = await runTracked(st, m.agentId, planPrompt, 'readonly', onData);
      if (g.status === 'cancelled') return;
      if (!r.ok) return finishMember(st, m, r);
      m.planOutput = clip((r.stdout || '').trim(), 60000);
      const allow = await requestApproval(st, m, m.planOutput);
      if (g.status === 'cancelled') return;
      if (!allow) { m.approval = allow === null ? 'expired' : 'denied'; m.output = m.planOutput; return finishMember(st, m, { ok: true, ms: r.ms, stdout: m.planOutput }); }
      m.approval = 'allowed';
      setMember(st, m, { status: 'running', phase: 'apply', output: '' });
      r = await runTracked(st, m.agentId, base + `\n\nThe user APPROVED your plan below. Carry it out now.\n\n--- approved plan ---\n${clip(m.planOutput, 20000)}`, 'auto', onData);
    } else {
      r = await runTracked(st, m.agentId, base, m.permission === 'auto' ? 'auto' : 'readonly', onData);
    }
    if (g.status === 'cancelled') return;
    finishMember(st, m, r);
  }
  function finishMember(st, m, r) {
    if (st.g.status === 'cancelled') return;
    if (r.stdout != null && !(m.approval && m.approval !== 'allowed')) m.output = (r.stdout || '').trim();
    m.truncated = !!r.truncated;
    setMember(st, m, { status: r.ok ? 'done' : 'failed', error: resultError(r), finishedAt: Date.now(), ms: (m.ms || 0) + (r.ms || 0) });
  }

  function requestApproval(st, m, summaryText) {
    const g = st.g;
    const a = { id: rid('a_'), memberId: m.id, agentId: m.agentId, name: m.name, kind: 'apply', summary: summaryText.slice(0, 8000), status: 'pending', createdAt: Date.now(), expiresAt: Date.now() + o.approvalTimeoutMs };
    g.approvals.push(a);
    setMember(st, m, { status: 'waiting-approval' });
    if (g.status === 'running') setGroupStatus(st, 'waiting-approval');
    emit(st, 'approval.requested', { approval: a });
    return new Promise((resolve) => {
      const timer = setTimeout(() => done(null, 'expired'), o.approvalTimeoutMs);
      const done = (v, status) => {
        clearTimeout(timer); st.approvals.delete(a.id);
        a.status = status; a.resolvedAt = Date.now();
        emit(st, 'approval.resolved', { approvalId: a.id, memberId: m.id, status });
        if (g.status === 'waiting-approval' && !g.approvals.some((x) => x.status === 'pending')) setGroupStatus(st, 'running');
        resolve(v);
      };
      st.approvals.set(a.id, done);
    });
  }

  function approve(id, b) {
    const st = groups.get(id); if (!st) throw err(404, '没有这个群 / no such group');
    const itemId = String(b.itemId || b.approvalId || '');
    const fn = st.approvals.get(itemId);
    if (!fn) throw err(409, '审批项不存在或已处理 / approval not pending', 'not-pending');
    fn(!!b.allow, b.allow ? 'allowed' : 'denied');
    return st.g;
  }

  function cancel(id) {
    const st = groups.get(id); if (!st) throw err(404, '没有这个群 / no such group');
    const g = st.g;
    if (TERMINAL.has(g.status)) return g;
    g.status = 'cancelled';
    for (const ac of st.aborts) ac.abort();
    for (const fn of [...st.approvals.values()]) fn(false, 'cancelled');
    for (const m of g.members) if (!TERMINAL.has(m.status)) { m.status = 'cancelled'; emit(st, 'member.status', { memberId: m.id, status: 'cancelled' }); }
    if (g.plan && !TERMINAL.has(g.plan.status)) g.plan.status = 'cancelled';
    if (!TERMINAL.has(g.conclusion.status)) g.conclusion.status = 'cancelled';
    setGroupStatus(st, 'cancelled', { error: '' });
    return g;
  }

  function removeGroup(id) {
    const st = groups.get(id); if (!st) return false;
    if (!TERMINAL.has(st.g.status)) throw err(409, '群还在运行，先取消 / cancel it first');
    groups.delete(id); try { fs.unlinkSync(path.join(groupsDir, id + '.json')); } catch (_) {}
    return true;
  }

  function events(id, since) {
    const st = groups.get(id); if (!st) throw err(404, '没有这个群 / no such group');
    const s = +since || 0;
    const evs = st.events.filter((e) => e.seq > s);
    const lost = st.events.length && st.events[0].seq > s + 1; // 内存里没有这么早的事件（重启或太久）：客户端应重读 GET /groups/:id
    return { events: evs, seq: st.g.seq || 0, status: st.g.status, resync: !!lost || (!st.events.length && s < (st.g.seq || 0)) };
  }
  function subscribe(id, fn) { const st = groups.get(id); if (!st) throw err(404, '没有这个群 / no such group'); st.listeners.add(fn); return () => st.listeners.delete(fn); }

  function shutdown() { for (const st of groups.values()) { if (!TERMINAL.has(st.g.status)) { for (const ac of st.aborts) ac.abort(); } if (st.saveTimer) { clearTimeout(st.saveTimer); persist(st, true); } } }

  // ---------- HTTP 路由（相对 /api 之后的段） ----------
  /** seg: ['agents', ...] 或 ['groups', ...]；返回 [status, body] 或 null（不归本模块）。SSE 由调用方处理。 */
  async function route(method, seg, body, query) {
    if (seg[0] === 'agents') {
      if (seg.length === 1 && method === 'GET') return [200, await list()];
      if (seg.length === 1 && (method === 'POST' || method === 'PUT')) return [200, { agent: upsert(body || {}) }];
      if (seg[1] === 'scan' && method === 'POST') { await scan(); return [200, { items: all(), scannedAt: state.scan.at }]; }
      if (seg.length === 2 && method === 'GET') { const a = get(seg[1]); return a ? [200, { agent: a }] : [404, { error: 'no such agent' }]; }
      if (seg.length === 2 && (method === 'POST' || method === 'PUT' || method === 'PATCH')) return [200, { agent: upsert({ ...(body || {}), id: seg[1] }) }];
      if (seg.length === 2 && method === 'DELETE') { const ok = remove(seg[1]); return [ok ? 200 : 404, { ok }]; }
      if (seg[2] === 'test' && method === 'POST') return [200, await test(seg[1], body || {})];
      return [404, { error: 'not found' }];
    }
    if (seg[0] === 'groups') {
      if (seg.length === 1 && method === 'GET') return [200, { items: [...groups.values()].map((s) => summary(s.g)).sort((a, b) => b.createdAt - a.createdAt) }];
      if (seg.length === 1 && method === 'POST') { if (!state.scan) await scan(); return [200, { group: createGroup(body || {}) }]; }
      const st = groups.get(seg[1]);
      if (!st) return [404, { error: 'no such group' }];
      if (seg.length === 2 && method === 'GET') return [200, { group: st.g }];
      if (seg.length === 2 && method === 'DELETE') return [200, { ok: removeGroup(seg[1]) }];
      if (seg[2] === 'events' && method === 'GET') return [200, events(seg[1], query?.get?.('since'))];
      if (seg[2] === 'cancel' && method === 'POST') return [200, { group: cancel(seg[1]) }];
      if (seg[2] === 'approve' && method === 'POST') return [200, { group: approve(seg[1], body || {}) }];
      return [404, { error: 'not found' }];
    }
    return null;
  }

  return { route, list, scan, upsert, remove, test, runAgent, createGroup, approve, cancel, events, subscribe, get, all, shutdown, groups: () => [...groups.values()].map((s) => s.g), FEATURES: ['agents', 'groups'] };
}

/**
 * 处理 /api/agents* /api/groups* 请求（hub 内嵌或独立 agents 服务共用）。
 * SSE：GET /api/groups/:id/events 带 Accept: text/event-stream 或 ?stream=1 → 先补发 since 之后的事件，再实时推送。
 */
async function handleAgentsHttp(agents, req, res, seg, u, readJson, send) {
  if (seg[0] === 'groups' && seg[2] === 'events' && req.method === 'GET' && (/text\/event-stream/.test(req.headers.accept || '') || u.searchParams.get('stream') === '1')) {
    let backlog; try { backlog = agents.events(seg[1], u.searchParams.get('since')); } catch (e) { return send(res, e.status || 500, { error: e.message }); }
    res.writeHead(200, { 'content-type': 'text/event-stream; charset=utf-8', 'cache-control': 'no-store', connection: 'keep-alive', 'x-accel-buffering': 'no' });
    const write = (ev) => res.write(`id: ${ev.seq}\nevent: ${ev.type}\ndata: ${JSON.stringify(ev)}\n\n`);
    for (const ev of backlog.events) write(ev);
    if (backlog.resync) res.write(`event: resync\ndata: {}\n\n`);
    const unsub = agents.subscribe(seg[1], (ev) => { write(ev); if (ev.type === 'group.status' && TERMINAL.has(ev.status)) setTimeout(() => res.end(), 50); });
    const ping = setInterval(() => res.write(': ping\n\n'), 15000);
    res.on('close', () => { clearInterval(ping); unsub(); });
    return;
  }
  const needsBody = ['POST', 'PUT', 'PATCH'].includes(req.method);
  const body = needsBody ? await readJson(req) : null;
  const r = await agents.route(req.method, seg, body, u.searchParams);
  if (!r) return send(res, 404, { error: 'not found' });
  return send(res, r[0], r[1]);
}

module.exports = { createAgents, handleAgentsHttp, splitCommand, parseVersion, runProcess, BUILTINS, PERMS };
