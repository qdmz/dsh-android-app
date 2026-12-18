// Agent 管理 + 协作群单元 / 集成测试（node --test host-tools/companion/test/agents.test.mjs）。
// 用 test/fake-agents/fake-agent.cjs 冒充 claude / codex / gemini / qwen / opencode / pi / dsh，不需要真实 CLI、网络或 root。
import test from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import fs from 'node:fs'; import os from 'node:os'; import path from 'node:path'; import http from 'node:http';
import { fileURLToPath } from 'node:url';
const require = createRequire(import.meta.url);
const here = path.dirname(fileURLToPath(import.meta.url));
const { createAgents, splitCommand, parseVersion, runProcess } = require('../hub/lib/agents.cjs');
const { startCompanion } = require('../hub/companion.cjs');
const { Vault } = require('../hub/lib/vault.cjs');

const FAKE = path.join(here, 'fake-agents', 'fake-agent.cjs');
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'agents-test-'));
const BIN = path.join(tmp, 'bin'); const LOG = path.join(tmp, 'log'); const WORK = path.join(tmp, 'work');
fs.mkdirSync(BIN); fs.mkdirSync(LOG); fs.mkdirSync(WORK);
// fake-agent 按 argv[1] 的文件名认身份：给每个名字一份同名副本
for (const n of ['claude', 'codex', 'gemini', 'qwen', 'opencode', 'pi', 'dsh', 'mycli']) {
  const js = path.join(BIN, n + '.cjs'); fs.copyFileSync(FAKE, js);
  fs.writeFileSync(path.join(BIN, n), `#!/bin/sh\nexec "${process.execPath}" "${js}" "$@"\n`, { mode: 0o755 });
}
process.env.FAKE_LOG = LOG;
const ORIG_PATH = process.env.PATH;
process.env.PATH = `${BIN}:${path.dirname(process.execPath)}:/usr/bin:/bin`; // 只让假 CLI 被找到
process.env.HOME = tmp; // 别扫到沙箱家目录里的真东西
const logOf = (n) => { try { return fs.readFileSync(path.join(LOG, n + '.log'), 'utf8').trim().split('\n').map((l) => JSON.parse(l)); } catch (_) { return []; } };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function waitFor(fn, ms = 15000, what = 'condition') { const t = Date.now(); for (;;) { const v = await fn(); if (v) return v; if (Date.now() - t > ms) throw new Error('timeout waiting for ' + what); await sleep(60); } }
const alive = (pid) => { try { process.kill(pid, 0); return true; } catch (_) { return false; } };

function mkAgents(sub, extra = {}) {
  const dir = path.join(tmp, sub); const vault = new Vault(path.join(dir, 'vault'));
  return { a: createAgents({ dataDir: path.join(dir, 'agents'), vault, approvalTimeoutMs: 60000, ...extra }), vault, dir };
}

test.after(() => { process.env.PATH = ORIG_PATH; fs.rmSync(tmp, { recursive: true, force: true }); });

test('splitCommand / parseVersion', () => {
  assert.deepEqual(splitCommand(`mycli -p {prompt} --name "a b" 'c d' e\\ f`), ['mycli', '-p', '{prompt}', '--name', 'a b', 'c d', 'e f']);
  assert.deepEqual(splitCommand(`x ""`), ['x', '']);
  assert.throws(() => splitCommand(`x "oops`), /quotes|引号/);
  assert.equal(parseVersion('codex-cli 0.178.0'), '0.178.0');
  assert.equal(parseVersion('2.1.139 (Claude Code)'), '2.1.139');
  assert.equal(parseVersion('v1.19.6-beta.1\n'), '1.19.6-beta.1');
  assert.equal(parseVersion('no version'), '');
});

test('runProcess: timeout kills the whole process group', async () => {
  const r = await runProcess('sh', ['-c', 'sleep 30 & echo $! > ' + path.join(LOG, 'grp.pid') + '; echo started; wait'], { timeoutMs: 800 });
  assert.equal(r.ok, false); assert.equal(r.timedOut, true); assert.match(r.stdout, /started/);
  const pid = +fs.readFileSync(path.join(LOG, 'grp.pid'), 'utf8');
  await waitFor(() => !alive(pid), 5000, 'grandchild killed');
});

test('runProcess: output cap', async () => {
  const r = await runProcess('sh', ['-c', 'yes x | head -c 50000'], { maxOutput: 1000 });
  assert.equal(r.stdout.length, 1000); assert.equal(r.truncated, true); assert.equal(r.ok, true);
});

test('scan finds built-in CLIs with versions; overrides; custom agents; secrets never returned', async () => {
  const { a, vault, dir } = mkAgents('scan');
  const l = await a.list();
  const ids = l.items.map((x) => x.id);
  assert.deepEqual(ids, ['claude', 'codex', 'gemini', 'qwen', 'opencode', 'pi', 'dsh']);
  for (const x of l.items) { assert.equal(x.available, true, x.id); assert.equal(x.kind, 'builtin'); assert.match(x.version, /^1\.2\.\d+$/); assert.equal(x.enabled, true); assert.equal(x.defaultPermission, 'ask'); }
  assert.ok(l.scannedAt > 0);
  // 覆盖：停用 + 默认权限
  const c = a.upsert({ id: 'codex', enabled: false, defaultPermission: 'auto' });
  assert.equal(c.enabled, false); assert.equal(c.defaultPermission, 'auto');
  assert.throws(() => a.upsert({ id: 'codex', defaultPermission: 'yolo' }), /defaultPermission/);
  assert.throws(() => a.remove('claude'), /内置|built-in/);
  // 自定义 CLI：参数模板 + 敏感环境变量
  const cli = a.upsert({ type: 'cli', name: 'My CLI', template: 'mycli -p {prompt}', env: [{ key: 'FAKE_SECRET', value: 'ENV-SECRET-123', secret: true }, { key: 'PLAIN', value: 'v' }], permissionArgs: { auto: '--allow-write', readonly: '--readonly' } });
  assert.equal(cli.kind, 'custom'); assert.equal(cli.available, true); assert.ok(cli.id.startsWith('c_'));
  assert.deepEqual(cli.env, [{ key: 'FAKE_SECRET', secret: true, hasValue: true }, { key: 'PLAIN', secret: false, value: 'v' }]);
  // OpenAI 兼容
  const oa = a.upsert({ type: 'openai', name: 'My LLM', baseUrl: 'http://127.0.0.1:1/v1/', model: 'm1', apiKey: 'SK-SECRET-999' });
  assert.equal(oa.hasApiKey, true); assert.equal(oa.baseUrl, 'http://127.0.0.1:1/v1'); assert.equal(oa.defaultPermission, 'readonly');
  assert.throws(() => a.upsert({ type: 'openai', name: 'x', baseUrl: 'ftp://x', model: 'm' }), /baseUrl/);
  assert.throws(() => a.upsert({ type: 'cli', name: 'x', template: '' }), /template/);
  const all = JSON.stringify((await a.list()).items);
  assert.ok(!all.includes('SK-SECRET-999') && !all.includes('ENV-SECRET-123'), 'secrets must not leak');
  for (const f of ['agents/agents.json', 'vault/vault.json.enc']) assert.ok(!fs.readFileSync(path.join(dir, f), 'utf8').includes('SECRET-'), f + ' must not contain plaintext secrets');
  // 跑：秘密环境变量传到子进程，模板 {prompt} 进参数，readonly 追加参数
  const t = await a.test(cli.id, {});
  assert.equal(t.ok, true, t.error); assert.match(t.output, /mycli answer \(ro\)/); assert.ok(t.ms >= 0);
  const last = logOf('mycli').pop(); assert.equal(last.env, 'ENV-SECRET-123'); assert.ok(last.args.includes('--readonly'));
  // stdin 形态（模板里没有 {prompt}）
  const cli2 = a.upsert({ type: 'cli', name: 'Stdin CLI', template: 'mycli -' });
  const t2 = await a.test(cli2.id, { prompt: 'via stdin please' });
  assert.match(t2.output, /via stdin please/);
  // 更新时不带 value 保留旧秘密，去掉该变量则删除
  a.upsert({ id: cli.id, env: [{ key: 'FAKE_SECRET', secret: true }] });
  assert.equal(vault.secret(`agent:${cli.id}:env:FAKE_SECRET`), 'ENV-SECRET-123');
  a.upsert({ id: cli.id, env: [] });
  assert.equal(vault.secret(`agent:${cli.id}:env:FAKE_SECRET`), null);
  assert.equal(a.remove(oa.id), true); assert.equal(vault.secret(`agent:${oa.id}:apiKey`), null);
  // 找不到命令的自定义 CLI
  const bad = a.upsert({ type: 'cli', name: 'Missing', template: 'does-not-exist-xyz {prompt}' });
  assert.equal(bad.available, false);
  const tb = await a.test(bad.id, {}); assert.equal(tb.ok, false); assert.match(tb.error, /not found|找不到/);
  // FAIL 时把 stderr 当错误
  const tf = await a.test('claude', { prompt: 'please FAIL' }); assert.equal(tf.ok, false); assert.match(tf.error, /fake failure/);
});

test('built-in permission arguments (readonly vs auto)', async () => {
  const { a } = mkAgents('perm');
  await a.scan();
  const exp = {
    claude: [['--permission-mode', 'plan'], ['--permission-mode', 'acceptEdits']],
    codex: [['--sandbox', 'read-only'], ['--full-auto']],
    gemini: [['--approval-mode', 'default'], ['--approval-mode', 'auto_edit']],
    qwen: [['--approval-mode', 'plan'], ['--approval-mode', 'auto-edit']],
    opencode: [['--agent', 'plan'], []],
    pi: [['--tools', 'read,grep,find,ls'], []],
    dsh: [['--permission-mode', 'read-only'], ['--permission-mode', 'workspace-write']],
  };
  for (const [id, [ro, rw]] of Object.entries(exp)) {
    const r1 = await a.runAgent(id, 'hello ' + id, { perm: 'readonly', cwd: WORK }); assert.equal(r1.ok, true, id + ' ' + r1.error + r1.stderr);
    assert.match(r1.stdout, /\(ro\)/, id);
    const l1 = logOf(id).pop(); for (let i = 0; i < ro.length; i += 2) { const k = l1.args.indexOf(ro[i]); assert.ok(k >= 0 && (ro[i + 1] == null || l1.args[k + 1] === ro[i + 1]), id + ' ro ' + l1.args.join(' ')); }
    assert.equal(fs.realpathSync(l1.cwd), fs.realpathSync(WORK));
    const r2 = await a.runAgent(id, 'hello ' + id, { perm: 'auto', cwd: WORK }); assert.match(r2.stdout, /\(rw\)/, id);
    const l2 = logOf(id).pop(); for (let i = 0; i < rw.length; i += 2) assert.ok(l2.args.includes(rw[i]) && (rw[i + 1] == null || l2.args.includes(rw[i + 1])), id + ' rw ' + l2.args.join(' '));
  }
});

test('OpenAI-compatible custom agent', async () => {
  let seenAuth = '', seenBody = null;
  const srv = http.createServer((req, res) => { let b = ''; req.on('data', (c) => { b += c; }); req.on('end', () => {
    seenAuth = req.headers.authorization; seenBody = JSON.parse(b);
    if (req.url !== '/v1/chat/completions') { res.writeHead(404); return res.end('{}'); }
    if (seenBody.messages.at(-1).content.includes('FAIL')) { res.writeHead(401, { 'content-type': 'application/json' }); return res.end('{"error":{"message":"bad key"}}'); }
    res.writeHead(200, { 'content-type': 'application/json' }); res.end(JSON.stringify({ choices: [{ message: { content: 'openai says: ' + seenBody.messages.at(-1).content.split('\n')[0] } }] }));
  }); });
  await new Promise((r) => srv.listen(0, '127.0.0.1', r));
  try {
    const { a } = mkAgents('oa'); await a.scan();
    const oa = a.upsert({ type: 'openai', name: 'LLM', baseUrl: `http://127.0.0.1:${srv.address().port}/v1`, model: 'deepseek-chat', apiKey: 'sk-test', systemPrompt: 'be brief' });
    const t = await a.test(oa.id, {}); assert.equal(t.ok, true, t.error); assert.match(t.output, /openai says/);
    assert.equal(seenAuth, 'Bearer sk-test'); assert.equal(seenBody.model, 'deepseek-chat'); assert.equal(seenBody.messages[0].role, 'system');
    const t2 = await a.test(oa.id, { prompt: 'FAIL' }); assert.equal(t2.ok, false); assert.match(t2.error, /HTTP 401: bad key/);
    // 群里 openai 成员强制 readonly
    const g = a.createGroup({ goal: 'compare options', mode: 'parallel', members: [{ agentId: oa.id, permission: 'auto' }, { agentId: 'codex', permission: 'readonly' }], cwd: WORK, leadAgentId: 'codex' });
    assert.equal(g.members[0].permission, 'readonly');
    await waitFor(() => ['done', 'failed'].includes(g.status), 15000, 'group done');
    assert.equal(g.status, 'done', g.error); assert.match(g.members[0].output, /openai says/);
  } finally { srv.close(); }
});

test('parallel group: members answer independently, lead synthesizes; events are ordered', async () => {
  const { a } = mkAgents('par');
  await a.scan();
  const g = a.createGroup({ goal: 'Which DB should we use?', mode: 'parallel', members: [{ agentId: 'claude', permission: 'readonly' }, { agentId: 'gemini', permission: 'readonly' }, { agentId: 'qwen', permission: 'auto' }], cwd: WORK, leadAgentId: 'claude' });
  assert.equal(g.members.length, 3); assert.equal(g.plan, null);
  await waitFor(() => g.status === 'done' || g.status === 'failed', 15000, 'group');
  assert.equal(g.status, 'done', g.error);
  for (const m of g.members) { assert.equal(m.status, 'done'); assert.match(m.output, /answer/); }
  assert.match(g.members[2].output, /\(rw\)/); assert.match(g.members[0].output, /\(ro\)/);
  assert.equal(g.conclusion.status, 'done'); assert.match(g.conclusion.output, /CONCLUSION by claude: 3 parts/);
  // 成员之间互相看不到：成员提示词里没有别人的输出
  for (const n of ['gemini', 'qwen']) assert.ok(!logOf(n).some((l) => /answer \(/.test(l.prompt)));
  const ev = a.events(g.id, 0);
  assert.equal(ev.status, 'done'); assert.ok(ev.events.length > 5);
  ev.events.forEach((e, i) => { if (i) assert.ok(e.seq > ev.events[i - 1].seq); });
  assert.ok(ev.events.some((e) => e.type === 'member.output'));
  assert.equal(ev.events.at(-1).type, 'group.status');
  assert.equal(a.events(g.id, ev.seq).events.length, 0);
  // 持久化 + 重载
  await sleep(500);
  const again = createAgents({ dataDir: path.join(tmp, 'par', 'agents'), vault: new Vault(path.join(tmp, 'par', 'vault')) });
  const r = await again.route('GET', ['groups', g.id], null, new URLSearchParams());
  assert.equal(r[0], 200); assert.equal(r[1].group.status, 'done'); assert.match(r[1].group.conclusion.output, /CONCLUSION/);
});

test('split group: lead plans N subtasks, each member gets one', async () => {
  const { a } = mkAgents('split');
  await a.scan();
  const g = a.createGroup({ goal: 'Refactor the project', mode: 'split', members: [{ agentId: 'codex', permission: 'readonly' }, { agentId: 'opencode', permission: 'readonly' }], cwd: WORK, leadAgentId: 'codex' });
  await waitFor(() => ['done', 'failed'].includes(g.status), 15000, 'split');
  assert.equal(g.status, 'done', g.error);
  assert.equal(g.plan.status, 'done'); assert.deepEqual(g.plan.tasks, ['subtask 1 for goal', 'subtask 2 for goal']);
  assert.equal(g.members[1].task, 'subtask 2 for goal');
  assert.ok(logOf('opencode').some((l) => l.prompt.includes('subtask 2 for goal')));
  assert.match(g.conclusion.output, /CONCLUSION by codex: 2 parts/);
  assert.equal(g.phase, 'synthesizing');
});

test('ask permission: plan → approval → apply (allow) / keep read-only (deny)', async () => {
  const { a } = mkAgents('ask');
  await a.scan();
  const wd = path.join(WORK, 'ask'); fs.mkdirSync(wd);
  const g = a.createGroup({ goal: 'WRITE a file', mode: 'parallel', members: [{ agentId: 'claude', permission: 'ask' }, { agentId: 'gemini', permission: 'ask' }], cwd: wd, leadAgentId: 'claude' });
  await waitFor(() => g.approvals.filter((x) => x.status === 'pending').length === 2, 15000, 'two approvals');
  assert.equal(g.status, 'waiting-approval');
  assert.ok(g.members.every((m) => m.status === 'waiting-approval'));
  assert.ok(!fs.existsSync(path.join(wd, 'claude.txt')), 'nothing written before approval');
  const ac = g.approvals.find((x) => x.agentId === 'claude'); const ag = g.approvals.find((x) => x.agentId === 'gemini');
  assert.match(ac.summary, /answer \(ro\)/);
  a.approve(g.id, { itemId: ac.id, allow: true });
  assert.throws(() => a.approve(g.id, { itemId: ac.id, allow: true }), /not pending|已处理/);
  a.approve(g.id, { itemId: ag.id, allow: false });
  await waitFor(() => ['done', 'failed'].includes(g.status), 15000, 'ask group');
  assert.equal(g.status, 'done', g.error);
  assert.equal(fs.readFileSync(path.join(wd, 'claude.txt'), 'utf8'), 'written by claude');
  assert.ok(!fs.existsSync(path.join(wd, 'gemini.txt')), 'denied member must not write');
  const mc = g.members.find((m) => m.agentId === 'claude'), mg = g.members.find((m) => m.agentId === 'gemini');
  assert.equal(mc.approval, 'allowed'); assert.match(mc.output, /wrote claude\.txt/); assert.match(mc.planOutput, /\(ro\)/);
  assert.equal(mg.approval, 'denied'); assert.match(mg.output, /\(ro\)/);
  assert.equal(ac.status, 'allowed'); assert.equal(ag.status, 'denied');
  const types = a.events(g.id, 0).events.map((e) => e.type);
  assert.ok(types.includes('approval.requested') && types.includes('approval.resolved'));
});

test('approval timeout counts as deny', async () => {
  const { a } = mkAgents('askto', { approvalTimeoutMs: 300 });
  await a.scan();
  const g = a.createGroup({ goal: 'WRITE something', mode: 'parallel', members: [{ agentId: 'qwen', permission: 'ask' }], cwd: WORK });
  await waitFor(() => ['done', 'failed'].includes(g.status), 15000, 'timeout group');
  assert.equal(g.members[0].approval, 'expired'); assert.equal(g.approvals[0].status, 'expired');
  assert.ok(!fs.existsSync(path.join(WORK, 'qwen.txt')));
});

test('cancel kills running members (whole process group) and resolves approvals', async () => {
  const { a } = mkAgents('cancel');
  await a.scan();
  const g = a.createGroup({ goal: 'SLEEP for a while', mode: 'parallel', members: [{ agentId: 'pi', permission: 'readonly' }, { agentId: 'dsh', permission: 'readonly' }], cwd: WORK, leadAgentId: 'dsh' });
  await waitFor(() => fs.existsSync(path.join(LOG, 'pi.child.pid')) && fs.existsSync(path.join(LOG, 'dsh.child.pid')), 10000, 'children started');
  const pids = ['pi', 'dsh'].map((n) => +fs.readFileSync(path.join(LOG, n + '.child.pid'), 'utf8'));
  assert.ok(pids.every(alive));
  a.cancel(g.id);
  assert.equal(g.status, 'cancelled');
  await waitFor(() => pids.every((p) => !alive(p)), 6000, 'children killed');
  assert.ok(g.members.every((m) => m.status === 'cancelled'));
  await sleep(300); assert.equal(g.status, 'cancelled');
  assert.equal(a.cancel(g.id).status, 'cancelled'); // 幂等
  // 删除已结束的群
  const r = await a.route('DELETE', ['groups', g.id], null, new URLSearchParams()); assert.equal(r[1].ok, true);
});

test('member failures: group still synthesizes from the rest; all-fail → failed', async () => {
  const { a } = mkAgents('fail');
  await a.scan();
  const broken = a.upsert({ type: 'cli', name: 'Broken', template: 'sh -c "echo broken >&2; exit 7"' });
  const g = a.createGroup({ goal: 'question', mode: 'parallel', members: [{ agentId: 'codex', permission: 'readonly' }, { agentId: broken.id, permission: 'readonly' }], cwd: WORK, leadAgentId: 'codex' });
  await waitFor(() => ['done', 'failed'].includes(g.status), 15000, 'g');
  assert.equal(g.status, 'done'); assert.match(g.error, /部分成员失败|some members failed/); assert.equal(g.members[1].status, 'failed'); assert.match(g.members[1].error, /broken/);
  const g2 = a.createGroup({ goal: 'FAIL everything', mode: 'parallel', members: [{ agentId: 'codex', permission: 'readonly' }], cwd: WORK });
  await waitFor(() => ['done', 'failed'].includes(g2.status), 15000, 'g2');
  assert.equal(g2.status, 'failed'); assert.equal(g2.conclusion.status, 'failed');
});

test('createGroup validation', async () => {
  const { a } = mkAgents('val');
  await a.scan();
  assert.throws(() => a.createGroup({ goal: '', members: [{ agentId: 'codex' }] }), /goal/);
  assert.throws(() => a.createGroup({ goal: 'x', mode: 'weird', members: [{ agentId: 'codex' }] }), /mode/);
  assert.throws(() => a.createGroup({ goal: 'x', members: [] }), /至少|at least/);
  assert.throws(() => a.createGroup({ goal: 'x', members: [{ agentId: 'nope' }] }), /没有这个 agent/);
  assert.throws(() => a.createGroup({ goal: 'x', members: [{ agentId: 'codex' }, { agentId: 'codex' }] }), /重复/);
  assert.throws(() => a.createGroup({ goal: 'x', members: [{ agentId: 'codex', permission: 'root' }] }), /permission/);
  assert.throws(() => a.createGroup({ goal: 'x', members: [{ agentId: 'codex' }], cwd: '/definitely/not/here' }), /cwd/);
  a.upsert({ id: 'gemini', enabled: false });
  assert.throws(() => a.createGroup({ goal: 'x', members: [{ agentId: 'gemini' }] }), /停用/);
});

// ---------- 经 hub HTTP：配对令牌、/v1 别名、能力探测、SSE、独立 agents 服务 + 转发 ----------
const j = async (base, p, o = {}) => { const r = await fetch(base + p, { ...o, headers: { 'content-type': 'application/json', ...(o.headers || {}) } }); const t = await r.text(); let b = null; try { b = t ? JSON.parse(t) : null; } catch (_) {} return { status: r.status, body: b, text: t }; };

async function sseCollect(url, headers, untilType, ms = 15000) {
  const ac = new AbortController(); const t = setTimeout(() => ac.abort(), ms);
  const r = await fetch(url, { headers: { accept: 'text/event-stream', ...headers }, signal: ac.signal });
  assert.equal(r.status, 200); assert.match(r.headers.get('content-type'), /event-stream/);
  const dec = new TextDecoder(); let buf = ''; const evs = [];
  try {
    for await (const chunk of r.body) {
      buf += dec.decode(chunk, { stream: true });
      let i; while ((i = buf.indexOf('\n\n')) >= 0) { const block = buf.slice(0, i); buf = buf.slice(i + 2); const d = block.split('\n').find((l) => l.startsWith('data: ')); if (d) { const e = JSON.parse(d.slice(6)); evs.push(e); if (untilType(e)) { ac.abort(); return evs; } } }
    }
  } catch (e) { if (!ac.signal.aborted) throw e; } finally { clearTimeout(t); }
  return evs;
}

test('hub (inline agents): auth, status features, /v1 alias, groups over HTTP + SSE', async () => {
  const dir = path.join(tmp, 'hub1');
  const c = startCompanion({ dataDir: dir, modules: ['credentials', 'agents'], hubPort: 18962, log: () => {} });
  await c.start();
  const H = 'http://127.0.0.1:18962';
  try {
    const st = (await j(H, '/api/status')).body;
    assert.equal(st.version, require('../hub/package.json').version);
    assert.ok(st.features.includes('agents') && st.features.includes('groups'));
    assert.equal(st.modules.agents.up, true); assert.equal(st.modules.agents.mode, 'inline');
    assert.equal((await j(H, '/api/agents')).status, 401);
    const tok = (await j(H, '/api/claim', { method: 'POST', body: '{"device":"t"}' })).body.token;
    const A = { 'x-companion-token': tok };
    const l = await j(H, '/api/agents', { headers: A }); assert.equal(l.status, 200); assert.equal(l.body.items.length, 7);
    const l2 = await j(H, '/v1/agents', { headers: A }); assert.equal(l2.status, 200);
    assert.equal((await j(H, '/api/v1/agents/scan', { method: 'POST', headers: A, body: '{}' })).status, 200);
    const add = await j(H, '/api/agents', { method: 'POST', headers: A, body: JSON.stringify({ type: 'openai', name: 'X', baseUrl: 'https://example.invalid/v1', model: 'm', apiKey: 'SECRET-KEY-HTTP' }) });
    assert.equal(add.status, 200); assert.ok(!add.text.includes('SECRET-KEY-HTTP'));
    assert.equal((await j(H, '/api/agents/' + add.body.agent.id, { method: 'DELETE', headers: A })).status, 200);
    const te = await j(H, '/api/agents/codex/test', { method: 'POST', headers: A, body: '{}' }); assert.equal(te.body.ok, true); assert.match(te.body.output, /codex answer/);
    const bad = await j(H, '/api/groups', { method: 'POST', headers: A, body: JSON.stringify({ goal: '', members: [] }) }); assert.equal(bad.status, 400); assert.match(bad.body.error, /goal/);
    const cg = await j(H, '/api/groups', { method: 'POST', headers: A, body: JSON.stringify({ goal: 'WRITE notes', mode: 'parallel', members: [{ agentId: 'codex', permission: 'ask' }], cwd: WORK, leadAgentId: 'codex' }) });
    assert.equal(cg.status, 200); const gid = cg.body.group.id;
    const evs = await sseCollect(`${H}/api/groups/${gid}/events?since=0`, A, (e) => e.type === 'approval.requested');
    const ap = evs.at(-1).approval; assert.equal(ap.status, 'pending');
    const one = await j(H, '/api/groups/' + gid, { headers: A }); assert.equal(one.body.group.status, 'waiting-approval');
    const list = await j(H, '/api/groups', { headers: A }); assert.equal(list.body.items[0].pendingApprovals, 1);
    assert.equal((await j(H, `/api/groups/${gid}/approve`, { method: 'POST', headers: A, body: JSON.stringify({ itemId: ap.id, allow: true }) })).status, 200);
    assert.equal((await j(H, `/api/groups/${gid}/approve`, { method: 'POST', headers: A, body: JSON.stringify({ itemId: ap.id, allow: true }) })).status, 409);
    let since = 0, status = '';
    await waitFor(async () => { const r = (await j(H, `/api/groups/${gid}/events?since=${since}`, { headers: A })).body; since = r.seq; status = r.status; return ['done', 'failed'].includes(status); }, 15000, 'poll done');
    assert.equal(status, 'done');
    assert.ok(fs.existsSync(path.join(WORK, 'codex.txt')));
    // 取消（再开一个慢的）
    const cg2 = await j(H, '/api/groups', { method: 'POST', headers: A, body: JSON.stringify({ goal: 'SLEEP now', mode: 'parallel', members: [{ agentId: 'claude', permission: 'readonly' }], cwd: WORK }) });
    await sleep(500);
    const cx = await j(H, `/api/groups/${cg2.body.group.id}/cancel`, { method: 'POST', headers: A, body: '{}' }); assert.equal(cx.body.group.status, 'cancelled');
    assert.equal((await j(H, '/api/groups/nope', { headers: A })).status, 404);
  } finally { await c.stop(); }
});

test('hub without agents module: clear 404 + features omit agents', async () => {
  const c = startCompanion({ dataDir: path.join(tmp, 'hub0'), modules: ['credentials'], hubPort: 18963, log: () => {} });
  await c.start();
  const H = 'http://127.0.0.1:18963';
  try {
    const st = (await j(H, '/api/status')).body; assert.ok(!st.features.includes('agents')); assert.equal(st.modules.agents.installed, false);
    const tok = (await j(H, '/api/claim', { method: 'POST', body: '{}' })).body.token;
    const r = await j(H, '/api/agents', { headers: { 'x-companion-token': tok } }); assert.equal(r.status, 404); assert.equal(r.body.error, 'agents-not-installed');
  } finally { await c.stop(); }
});

test('root layout: standalone agents service (secret) + hub proxy incl. SSE', async () => {
  const secret = 'agents-secret-xyz';
  const svc = startCompanion({ dataDir: path.join(tmp, 'svc'), agentsDataDir: path.join(tmp, 'svc-agents'), modules: ['agents'], agentsPort: 18974, agentsSecret: secret, log: () => {} });
  await svc.start();
  const hub = startCompanion({ dataDir: path.join(tmp, 'hub2'), modules: ['credentials'], hubPort: 18972, agentsPort: 18974, agentsSecret: secret, log: () => {} });
  await hub.start();
  const H = 'http://127.0.0.1:18972';
  try {
    assert.equal((await j('http://127.0.0.1:18974', '/api/agents')).status, 401, 'service needs the secret');
    assert.equal((await j('http://127.0.0.1:18974', '/status', { headers: { 'x-agents-secret': 'wrong-secret-xyz!' } })).status, 401);
    const st = (await j(H, '/api/status')).body;
    assert.equal(st.modules.agents.mode, 'service'); assert.equal(st.modules.agents.up, true); assert.ok(st.features.includes('groups'));
    const tok = (await j(H, '/api/claim', { method: 'POST', body: '{}' })).body.token; const A = { 'x-companion-token': tok };
    assert.equal((await j(H, '/api/agents', {})).status, 401, 'hub still checks the phone token');
    const l = await j(H, '/api/agents', { headers: A }); assert.equal(l.status, 200); assert.equal(l.body.items.length, 7);
    const add = await j(H, '/api/agents', { method: 'POST', headers: A, body: JSON.stringify({ type: 'openai', name: 'Y', baseUrl: 'https://x.invalid', model: 'm', apiKey: 'PROXY-SECRET' }) });
    assert.equal(add.status, 200); assert.equal(add.body.agent.hasApiKey, true);
    const cg = await j(H, '/api/groups', { method: 'POST', headers: A, body: JSON.stringify({ goal: 'hello team', mode: 'split', members: [{ agentId: 'gemini', permission: 'readonly' }, { agentId: 'qwen', permission: 'readonly' }], cwd: WORK, leadAgentId: 'gemini' }) });
    assert.equal(cg.status, 200, cg.text);
    const evs = await sseCollect(`${H}/api/groups/${cg.body.group.id}/events?stream=1`, A, (e) => e.type === 'group.status' && ['done', 'failed'].includes(e.status));
    assert.equal(evs.at(-1).status, 'done');
    const g = (await j(H, '/api/groups/' + cg.body.group.id, { headers: A })).body.group;
    assert.match(g.conclusion.output, /CONCLUSION by gemini: 2 parts/);
    await svc.stop();
    const down = await j(H, '/api/agents', { headers: A }); assert.equal(down.status, 503); assert.equal(down.body.error, 'agents-service-down');
    const st2 = (await j(H, '/api/status')).body; assert.equal(st2.modules.agents.up, false); assert.ok(!st2.features.includes('agents'));
  } finally { await hub.stop(); try { await svc.stop(); } catch (_) {} }
});
