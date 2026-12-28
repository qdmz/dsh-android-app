'use strict';
// 连接器：GitHub（PAT）、Gitee（私人令牌）、Gmail / Google Drive（OAuth，自建客户端）、阿里云盘（开放平台扫码授权）。
// 秘密（token / refresh token / client secret）只在 vault 里，状态与工具结果里不含它们。
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const env = process.env;
const GH_API = env.COMPANION_GITHUB_API || 'https://api.github.com';
const GT_API = (env.COMPANION_GITEE_API || 'https://gitee.com/api/v5').replace(/\/+$/, '');
const G_AUTH = 'https://accounts.google.com/o/oauth2/v2/auth';
const G_TOKEN = env.COMPANION_GOOGLE_TOKEN_URL || 'https://oauth2.googleapis.com/token';
const ALI_API = env.COMPANION_ALIPAN_API || 'https://openapi.alipan.com';

const S = (props, req = []) => ({ type: 'object', properties: props, required: req });
const str = (d) => ({ type: 'string', description: d });
const num = (d) => ({ type: 'number', description: d });
const bool = (d) => ({ type: 'boolean', description: d });

async function jfetch(url, opt = {}) {
  const r = await fetch(url, { ...opt, signal: AbortSignal.timeout(opt.timeout || 30000) });
  const text = await r.text();
  let j; try { j = text ? JSON.parse(text) : {}; } catch (_) { j = { raw: text.slice(0, 500) }; }
  if (!r.ok) { const e = new Error(`HTTP ${r.status}: ${(j && (j.message || j.error_description || (j.error && (j.error.message || j.error)) || j.code)) || text.slice(0, 200)}`); e.status = r.status; e.body = j; throw e; }
  return j;
}

function safePath(p, ctx, forWrite) {
  const abs = path.resolve(String(p || ''));
  for (const deny of ctx.denyDirs) if (abs === deny || abs.startsWith(deny + path.sep)) throw new Error('不允许访问这个路径');
  if (forWrite) fs.mkdirSync(path.dirname(abs), { recursive: true });
  return abs;
}

// ================= GitHub =================
function github(ctx) {
  const v = ctx.vault;
  const tok = () => (v.connector('github') || {}).token || '';
  const gh = (p, opt = {}) => jfetch(GH_API + p, { ...opt, headers: { accept: 'application/vnd.github+json', 'user-agent': 'dsh-mobile-companion', 'x-github-api-version': '2022-11-28', ...(tok() ? { authorization: 'Bearer ' + tok() } : {}), ...(opt.body ? { 'content-type': 'application/json' } : {}), ...(opt.headers || {}) } });
  const pick = (o, ks) => Object.fromEntries(ks.filter((k) => o[k] !== undefined).map((k) => [k, o[k]]));
  const issueLite = (i) => ({ number: i.number, title: i.title, state: i.state, user: i.user && i.user.login, labels: (i.labels || []).map((l) => l.name), comments: i.comments, updated_at: i.updated_at, url: i.html_url, pull_request: !!i.pull_request });
  return {
    id: 'github', name: 'GitHub', auth: 'token',
    configured: () => !!tok(),
    async status() { const c = v.connector('github'); return c && c.token ? { connected: true, account: c.login || '' } : { connected: false }; },
    async configure(b) {
      const token = String(b.token || '').trim();
      if (!token) throw Object.assign(new Error('需要 token'), { status: 400 });
      const prev = v.connector('github'); v.setConnector('github', { token });
      try { const u = await gh('/user'); v.setConnector('github', { token, login: u.login }); return { connected: true, account: u.login }; }
      catch (e) { v.setConnector('github', prev); throw e; }
    },
    async test() { const u = await gh('/user'); const rl = await gh('/rate_limit'); return { ok: true, account: u.login, rateRemaining: rl.rate && rl.rate.remaining }; },
    async disconnect() { v.setConnector('github', null); },
    tools: () => [
      { name: 'get_me', description: '当前 GitHub 账号信息', inputSchema: S({}), annotations: { readOnlyHint: true }, handler: async () => pick(await gh('/user'), ['login', 'name', 'html_url', 'public_repos', 'company', 'email']) },
      { name: 'search_repositories', description: '搜索仓库（GitHub 搜索语法）', inputSchema: S({ query: str('如 "dsh user:qdmz"'), perPage: num('默认 10') }, ['query']), annotations: { readOnlyHint: true },
        handler: async (a) => (await gh(`/search/repositories?q=${encodeURIComponent(a.query)}&per_page=${a.perPage || 10}`)).items.map((r) => ({ full_name: r.full_name, description: r.description, stars: r.stargazers_count, private: r.private, url: r.html_url, updated_at: r.updated_at })) },
      { name: 'get_repository', description: '仓库详情', inputSchema: S({ owner: str(''), repo: str('') }, ['owner', 'repo']), annotations: { readOnlyHint: true },
        handler: async (a) => pick(await gh(`/repos/${a.owner}/${a.repo}`), ['full_name', 'description', 'default_branch', 'private', 'stargazers_count', 'forks_count', 'open_issues_count', 'html_url', 'pushed_at', 'language']) },
      { name: 'get_file_contents', description: '读取文件内容或列出目录', inputSchema: S({ owner: str(''), repo: str(''), path: str('文件或目录路径，根目录传空'), ref: str('分支/标签/提交，可选') }, ['owner', 'repo']), annotations: { readOnlyHint: true },
        handler: async (a) => {
          const j = await gh(`/repos/${a.owner}/${a.repo}/contents/${String(a.path || '').replace(/^\/+/, '')}${a.ref ? '?ref=' + encodeURIComponent(a.ref) : ''}`);
          if (Array.isArray(j)) return j.map((x) => ({ name: x.name, path: x.path, type: x.type, size: x.size }));
          const text = j.encoding === 'base64' ? Buffer.from(j.content, 'base64').toString('utf8') : j.content;
          return { path: j.path, size: j.size, sha: j.sha, content: text && text.length > 200000 ? text.slice(0, 200000) + '\n…(截断)' : text };
        } },
      { name: 'list_issues', description: '列出 issue（含 PR，pull_request 字段区分）', inputSchema: S({ owner: str(''), repo: str(''), state: str('open|closed|all，默认 open'), perPage: num('默认 20') }, ['owner', 'repo']), annotations: { readOnlyHint: true },
        handler: async (a) => (await gh(`/repos/${a.owner}/${a.repo}/issues?state=${a.state || 'open'}&per_page=${a.perPage || 20}`)).map(issueLite) },
      { name: 'get_issue', description: 'issue 详情与评论', inputSchema: S({ owner: str(''), repo: str(''), number: num('') }, ['owner', 'repo', 'number']), annotations: { readOnlyHint: true },
        handler: async (a) => { const i = await gh(`/repos/${a.owner}/${a.repo}/issues/${a.number}`); const cs = await gh(`/repos/${a.owner}/${a.repo}/issues/${a.number}/comments?per_page=50`); return { ...issueLite(i), body: i.body, comments: cs.map((c) => ({ user: c.user && c.user.login, body: c.body, created_at: c.created_at })) }; } },
      { name: 'search_issues', description: '搜索 issue / PR（GitHub 搜索语法）', inputSchema: S({ query: str('如 "repo:qdmz/dsh-android-app is:open"'), perPage: num('默认 20') }, ['query']), annotations: { readOnlyHint: true },
        handler: async (a) => (await gh(`/search/issues?q=${encodeURIComponent(a.query)}&per_page=${a.perPage || 20}`)).items.map(issueLite) },
      { name: 'list_pull_requests', description: '列出 PR', inputSchema: S({ owner: str(''), repo: str(''), state: str('open|closed|all'), perPage: num('') }, ['owner', 'repo']), annotations: { readOnlyHint: true },
        handler: async (a) => (await gh(`/repos/${a.owner}/${a.repo}/pulls?state=${a.state || 'open'}&per_page=${a.perPage || 20}`)).map((p) => ({ number: p.number, title: p.title, state: p.state, user: p.user && p.user.login, head: p.head && p.head.ref, base: p.base && p.base.ref, draft: p.draft, url: p.html_url, updated_at: p.updated_at })) },
      { name: 'list_commits', description: '最近提交', inputSchema: S({ owner: str(''), repo: str(''), sha: str('分支或提交，可选'), perPage: num('默认 20') }, ['owner', 'repo']), annotations: { readOnlyHint: true },
        handler: async (a) => (await gh(`/repos/${a.owner}/${a.repo}/commits?per_page=${a.perPage || 20}${a.sha ? '&sha=' + encodeURIComponent(a.sha) : ''}`)).map((c) => ({ sha: c.sha.slice(0, 12), message: c.commit.message.split('\n')[0], author: c.commit.author && c.commit.author.name, date: c.commit.author && c.commit.author.date })) },
      { name: 'create_issue', description: '新建 issue（写操作）', inputSchema: S({ owner: str(''), repo: str(''), title: str(''), body: str(''), labels: { type: 'array', items: { type: 'string' } } }, ['owner', 'repo', 'title']),
        handler: async (a) => { const i = await gh(`/repos/${a.owner}/${a.repo}/issues`, { method: 'POST', body: JSON.stringify({ title: a.title, body: a.body || '', labels: a.labels || [] }) }); return { number: i.number, url: i.html_url }; } },
      { name: 'add_issue_comment', description: '在 issue / PR 下评论（写操作）', inputSchema: S({ owner: str(''), repo: str(''), number: num(''), body: str('') }, ['owner', 'repo', 'number', 'body']),
        handler: async (a) => { const c = await gh(`/repos/${a.owner}/${a.repo}/issues/${a.number}/comments`, { method: 'POST', body: JSON.stringify({ body: a.body }) }); return { id: c.id, url: c.html_url }; } },
      { name: 'github_actions_runs', description: '列出仓库 GitHub Actions 运行记录', inputSchema: S({ owner: str(''), repo: str(''), perPage: num('默认 20') }, ['owner', 'repo']), annotations: { readOnlyHint: true },
        handler: async (a) => { const d = await gh(`/repos/${encodeURIComponent(a.owner)}/${encodeURIComponent(a.repo)}/actions/runs?per_page=${Math.min(100, Math.max(1, +a.perPage || 20))}`); return { runs: (d.workflow_runs || []).map((run) => ({ id: run.id, name: run.name || '', displayTitle: run.display_title || '', workflowId: run.workflow_id ?? null, runNumber: run.run_number ?? null, event: run.event || '', status: run.status || '', conclusion: run.conclusion ?? null, branch: run.head_branch || '', headSha: run.head_sha || '', htmlUrl: run.html_url || '', createdAt: run.created_at || '', updatedAt: run.updated_at || '', actor: run.actor && typeof run.actor.login === 'string' ? run.actor.login : '' })) }; } },
      { name: 'github_actions_dispatch', description: '触发 GitHub Actions workflow（写操作）', inputSchema: S({ owner: str(''), repo: str(''), workflow: str('workflow 文件名如 ci.yml 或数字 id'), ref: str('分支或 tag 名') }, ['owner', 'repo', 'workflow', 'ref']), annotations: { readOnlyHint: false },
        handler: async (a) => { await gh(`/repos/${encodeURIComponent(a.owner)}/${encodeURIComponent(a.repo)}/actions/workflows/${encodeURIComponent(a.workflow)}/dispatches`, { method: 'POST', body: JSON.stringify({ ref: a.ref }) }); return { dispatched: true, workflow: a.workflow, ref: a.ref }; } },
    ],
  };
}

// ================= Gitee =================
// OpenAPI v5（https://gitee.com/api/v5）：私人令牌按官方口径走 access_token 参数
// （设置 → 安全设置 → 私人令牌，scope 建议 user_info/projects/pull_requests/issues/notes）。
// token 只拼进请求 URL，绝不进日志、错误信息与工具回包（jfetch 的错误只带状态与响应 message）。
// 流水线（Gitee Go）无公开 OpenAPI v5 端点（官方帮助中心与 swagger 均未见；gitee-cli 走的是
// 未公开的内部网关），故本连接器不提供流水线工具，App 侧给跳转链接 + 状态占位。
function gitee(ctx) {
  const v = ctx.vault;
  const tok = () => (v.connector('gitee') || {}).token || '';
  const gt = (p, params = {}) => {
    const u = new URL(GT_API + p);
    for (const [k, val] of Object.entries(params)) if (val !== undefined && val !== null && val !== '') u.searchParams.set(k, String(val));
    if (tok()) u.searchParams.set('access_token', tok());
    return jfetch(u.toString(), { headers: { accept: 'application/json', 'user-agent': 'dsh-mobile-companion' } });
  };
  const pick = (o, ks) => Object.fromEntries(ks.filter((k) => o && o[k] !== undefined).map((k) => [k, o[k]]));
  const enc = encodeURIComponent;
  const pageParams = (a) => ({ page: Math.max(1, +a.page || 1), per_page: Math.min(100, Math.max(1, +a.perPage || 20)) });
  const pullState = (s) => (['open', 'closed', 'merged', 'all'].includes(s) ? s : 'open');
  const issueState = (s) => (['open', 'progressing', 'closed', 'rejected', 'all'].includes(s) ? s : 'open');
  const repoLite = (r) => ({
    full_name: r.full_name, name: r.name, owner: (r.owner && r.owner.login) || (r.namespace && r.namespace.path) || '',
    description: r.description, private: !!r.private, default_branch: r.default_branch, language: r.language,
    stars: r.stargazers_count, forks: r.forks_count, open_issues: r.open_issues_count,
    url: r.html_url, updated_at: r.updated_at, pushed_at: r.pushed_at,
  });
  const pullLite = (p) => ({
    number: p.number, title: p.title, state: p.state, user: p.user && p.user.login,
    head: p.head && (p.head.ref || p.head.label), base: p.base && (p.base.ref || p.base.label),
    draft: !!p.draft, mergeable: p.mergeable, comments: p.comments,
    created_at: p.created_at, updated_at: p.updated_at, url: p.html_url,
  });
  const issueLite = (i) => ({
    number: i.number, title: i.title, state: i.state, user: i.user && i.user.login,
    labels: (i.labels || []).map((l) => l.name), comments: i.comments,
    created_at: i.created_at, updated_at: i.updated_at, url: i.html_url,
    repo: i.repository && i.repository.full_name,
  });
  return {
    id: 'gitee', name: 'Gitee', auth: 'token',
    configured: () => !!tok(),
    async status() { const c = v.connector('gitee'); return c && c.token ? { connected: true, account: c.login || '' } : { connected: false }; },
    async configure(b) {
      const token = String(b.token || '').trim();
      if (!token) throw Object.assign(new Error('需要 token'), { status: 400 });
      const prev = v.connector('gitee'); v.setConnector('gitee', { token });
      try { const u = await gt('/user'); v.setConnector('gitee', { token, login: u.login }); return { connected: true, account: u.login }; }
      catch (e) { v.setConnector('gitee', prev); throw e; }
    },
    async test() { const u = await gt('/user'); return { ok: true, account: u.login, name: u.name || '' }; },
    async disconnect() { v.setConnector('gitee', null); },
    tools: () => [
      { name: 'gitee_user', description: '当前 Gitee 账号信息', inputSchema: S({}), annotations: { readOnlyHint: true },
        handler: async () => pick(await gt('/user'), ['login', 'name', 'html_url', 'public_repos', 'followers', 'following', 'created_at']) },
      { name: 'gitee_repos', description: '列出授权用户可见的仓库', inputSchema: S({ page: num('默认 1'), perPage: num('默认 20，最多 100'), type: str('all|owner|public|private|member，默认 all'), sort: str('created|updated|pushed|full_name') }), annotations: { readOnlyHint: true },
        handler: async (a) => (await gt('/user/repos', { ...pageParams(a), type: a.type || 'all', sort: a.sort })).map(repoLite) },
      { name: 'gitee_pulls', description: '列出仓库的 Pull Request', inputSchema: S({ owner: str('仓库所属空间（个人/组织 path）'), repo: str('仓库 path'), state: str('open|closed|merged|all，默认 open'), page: num(''), perPage: num('默认 20') }, ['owner', 'repo']), annotations: { readOnlyHint: true },
        handler: async (a) => (await gt(`/repos/${enc(a.owner)}/${enc(a.repo)}/pulls`, { state: pullState(a.state), ...pageParams(a) })).map(pullLite) },
      { name: 'gitee_pull_detail', description: 'Pull Request 详情', inputSchema: S({ owner: str(''), repo: str(''), number: num('PR 编号') }, ['owner', 'repo', 'number']), annotations: { readOnlyHint: true },
        handler: async (a) => { const p = await gt(`/repos/${enc(a.owner)}/${enc(a.repo)}/pulls/${enc(a.number)}`); return { ...pullLite(p), body: p.body, merged_at: p.merged_at, closed_at: p.closed_at, changed_files: p.changed_files, additions: p.additions, deletions: p.deletions }; } },
      { name: 'gitee_issues', description: '列出仓库的 Issue', inputSchema: S({ owner: str('仓库所属空间（个人/组织 path）'), repo: str('仓库 path'), state: str('open|progressing|closed|rejected|all，默认 open'), page: num(''), perPage: num('默认 20') }, ['owner', 'repo']), annotations: { readOnlyHint: true },
        handler: async (a) => (await gt(`/repos/${enc(a.owner)}/${enc(a.repo)}/issues`, { state: issueState(a.state), ...pageParams(a) })).map(issueLite) },
    ],
  };
}

// ================= Google（Gmail / Drive 共用一个 OAuth 客户端）=================
const GOOGLE_SCOPES = {
  gmail: ['https://www.googleapis.com/auth/gmail.modify', 'openid', 'email'],
  gdrive: ['https://www.googleapis.com/auth/drive', 'openid', 'email'],
};

function google(ctx, which) {
  const v = ctx.vault;
  const name = which === 'gmail' ? 'Gmail' : 'Google Drive';
  const client = () => v.connector('google-client') || {};
  const me = () => v.connector(which) || {};
  let access = null; // { token, exp }
  const pending = ctx.oauthPending; // state -> { which, verifier, redirectUri, at }
  const redirectUri = () => `http://127.0.0.1:${ctx.port}/oauth/google/callback`;

  async function token() {
    if (access && access.exp > Date.now() + 60000) return access.token;
    const c = client(), m = me();
    if (!m.refreshToken) throw new Error(`${name} 还没有授权`);
    const j = await jfetch(G_TOKEN, { method: 'POST', headers: { 'content-type': 'application/x-www-form-urlencoded' }, body: new URLSearchParams({ client_id: c.clientId, client_secret: c.clientSecret || '', grant_type: 'refresh_token', refresh_token: m.refreshToken }) });
    access = { token: j.access_token, exp: Date.now() + (j.expires_in || 3600) * 1000 };
    return access.token;
  }
  const g = async (url, opt = {}) => jfetch(url, { ...opt, headers: { authorization: 'Bearer ' + (await token()), ...(opt.headers || {}) } });

  async function exchange(code, st) {
    const c = client();
    const j = await jfetch(G_TOKEN, { method: 'POST', headers: { 'content-type': 'application/x-www-form-urlencoded' }, body: new URLSearchParams({ client_id: c.clientId, client_secret: c.clientSecret || '', grant_type: 'authorization_code', code, code_verifier: st.verifier, redirect_uri: st.redirectUri }) });
    if (!j.refresh_token) throw new Error('Google 没返回 refresh token（请在 Google 账号「第三方访问」里移除本应用后重试）');
    let email = '';
    try { email = JSON.parse(Buffer.from(String(j.id_token || '').split('.')[1] || '', 'base64url').toString()).email || ''; } catch (_) {}
    v.setConnector(st.which, { refreshToken: j.refresh_token, email, scope: j.scope || '' });
    access = { token: j.access_token, exp: Date.now() + (j.expires_in || 3600) * 1000 };
    ctx.audit({ kind: 'connector', connector: st.which, action: 'authorized', account: email });
    return { connected: true, account: email };
  }

  const b64url = (s) => Buffer.from(s).toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  const header = (msg, n) => ((msg.payload && msg.payload.headers) || []).find((h) => h.name.toLowerCase() === n.toLowerCase())?.value || '';
  function bodyText(p) {
    if (!p) return '';
    if (p.mimeType === 'text/plain' && p.body && p.body.data) return Buffer.from(p.body.data, 'base64').toString('utf8');
    for (const q of p.parts || []) { const t = bodyText(q); if (t) return t; }
    if (p.mimeType === 'text/html' && p.body && p.body.data) return Buffer.from(p.body.data, 'base64').toString('utf8').replace(/<style[\s\S]*?<\/style>|<script[\s\S]*?<\/script>/gi, '').replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ');
    return '';
  }
  function rfc822(a) {
    const lines = [`To: ${a.to}`, ...(a.cc ? [`Cc: ${a.cc}`] : []), `Subject: =?UTF-8?B?${Buffer.from(a.subject || '').toString('base64')}?=`, 'MIME-Version: 1.0', 'Content-Type: text/plain; charset=UTF-8', 'Content-Transfer-Encoding: base64', '', Buffer.from(a.body || '').toString('base64')];
    return b64url(lines.join('\r\n'));
  }

  const GM = 'https://gmail.googleapis.com/gmail/v1/users/me';
  const DR = 'https://www.googleapis.com/drive/v3';
  const gmailTools = [
    { name: 'gmail_search', description: '搜索邮件（Gmail 搜索语法，如 "from:x newer_than:7d"）', inputSchema: S({ query: str(''), max: num('默认 10，最多 50') }), annotations: { readOnlyHint: true },
      handler: async (a) => {
        const l = await g(`${GM}/messages?maxResults=${Math.min(+a.max || 10, 50)}&q=${encodeURIComponent(a.query || '')}`);
        const out = [];
        for (const m of l.messages || []) { const d = await g(`${GM}/messages/${m.id}?format=metadata&metadataHeaders=From&metadataHeaders=Subject&metadataHeaders=Date`); out.push({ id: d.id, threadId: d.threadId, from: header(d, 'From'), subject: header(d, 'Subject'), date: header(d, 'Date'), snippet: d.snippet, labels: d.labelIds }); }
        return out;
      } },
    { name: 'gmail_read', description: '读一封邮件正文', inputSchema: S({ id: str('邮件 id') }, ['id']), annotations: { readOnlyHint: true },
      handler: async (a) => { const d = await g(`${GM}/messages/${a.id}?format=full`); const t = bodyText(d.payload); return { id: d.id, from: header(d, 'From'), to: header(d, 'To'), subject: header(d, 'Subject'), date: header(d, 'Date'), body: t.length > 50000 ? t.slice(0, 50000) + '…' : t, attachments: (d.payload.parts || []).filter((p) => p.filename).map((p) => ({ filename: p.filename, size: p.body && p.body.size })) }; } },
    { name: 'gmail_create_draft', description: '新建草稿（不发送）', inputSchema: S({ to: str(''), cc: str(''), subject: str(''), body: str('纯文本') }, ['to', 'subject', 'body']),
      handler: async (a) => { const d = await g(`${GM}/drafts`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ message: { raw: rfc822(a) } }) }); return { draftId: d.id }; } },
    { name: 'gmail_send', description: '发送邮件（写操作，发出即无法撤回，调用前先和用户确认收件人与内容）', inputSchema: S({ to: str(''), cc: str(''), subject: str(''), body: str('纯文本') }, ['to', 'subject', 'body']), annotations: { destructiveHint: true },
      handler: async (a) => { const d = await g(`${GM}/messages/send`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ raw: rfc822(a) }) }); ctx.audit({ kind: 'connector', connector: 'gmail', action: 'send', to: a.to }); return { id: d.id }; } },
    { name: 'gmail_list_labels', description: '标签列表', inputSchema: S({}), annotations: { readOnlyHint: true }, handler: async () => (await g(`${GM}/labels`)).labels.map((l) => ({ id: l.id, name: l.name, type: l.type })) },
  ];
  const driveTools = [
    { name: 'drive_search', description: '搜索 Drive 文件（按名称或全文；也可传原生 q 语法）', inputSchema: S({ text: str('关键词'), q: str('原生查询，如 "mimeType=\'application/pdf\'"'), max: num('默认 20') }), annotations: { readOnlyHint: true },
      handler: async (a) => { const q = a.q || (a.text ? `(name contains '${String(a.text).replace(/'/g, "\\'")}' or fullText contains '${String(a.text).replace(/'/g, "\\'")}') and trashed=false` : 'trashed=false'); return (await g(`${DR}/files?pageSize=${a.max || 20}&q=${encodeURIComponent(q)}&fields=files(id,name,mimeType,size,modifiedTime,webViewLink,parents)`)).files; } },
    { name: 'drive_list', description: '列出文件夹内容（folderId 默认 root）', inputSchema: S({ folderId: str(''), max: num('') }), annotations: { readOnlyHint: true },
      handler: async (a) => (await g(`${DR}/files?pageSize=${a.max || 50}&orderBy=folder,name&q=${encodeURIComponent(`'${a.folderId || 'root'}' in parents and trashed=false`)}&fields=files(id,name,mimeType,size,modifiedTime,webViewLink)`)).files },
    { name: 'drive_read_text', description: '读取文档文本（Google 文档/表格导出为文本/CSV，普通文本文件直接读）', inputSchema: S({ fileId: str('') }, ['fileId']), annotations: { readOnlyHint: true },
      handler: async (a) => {
        const f = await g(`${DR}/files/${a.fileId}?fields=id,name,mimeType,size`);
        const exp = { 'application/vnd.google-apps.document': 'text/plain', 'application/vnd.google-apps.spreadsheet': 'text/csv', 'application/vnd.google-apps.presentation': 'text/plain' }[f.mimeType];
        const url = exp ? `${DR}/files/${a.fileId}/export?mimeType=${encodeURIComponent(exp)}` : `${DR}/files/${a.fileId}?alt=media`;
        const r = await fetch(url, { headers: { authorization: 'Bearer ' + (await token()) } });
        if (!r.ok) throw new Error('HTTP ' + r.status);
        const t = await r.text(); return { name: f.name, mimeType: f.mimeType, text: t.length > 100000 ? t.slice(0, 100000) + '…' : t };
      } },
    { name: 'drive_download', description: '下载文件到服务器本地路径', inputSchema: S({ fileId: str(''), dest: str('服务器上的保存路径（目录或文件）') }, ['fileId']),
      handler: async (a) => {
        const f = await g(`${DR}/files/${a.fileId}?fields=id,name,mimeType`);
        let dest = a.dest ? safePath(a.dest, ctx, true) : path.join(ctx.downloadDir, f.name);
        if (fs.existsSync(dest) && fs.statSync(dest).isDirectory()) dest = path.join(dest, f.name);
        const r = await fetch(`${DR}/files/${a.fileId}?alt=media`, { headers: { authorization: 'Bearer ' + (await token()) } });
        if (!r.ok) throw new Error('HTTP ' + r.status + '（Google 文档请用 drive_read_text）');
        fs.writeFileSync(dest, Buffer.from(await r.arrayBuffer()), { mode: 0o644 }); try { fs.chmodSync(dest, 0o644); } catch (_) {} return { saved: dest, bytes: fs.statSync(dest).size };
      } },
    { name: 'drive_upload', description: '把服务器本地文件上传到 Drive（写操作）', inputSchema: S({ path: str('本地文件路径'), folderId: str('目标文件夹，默认根目录'), name: str('可选新文件名') }, ['path']),
      handler: async (a) => {
        const p = safePath(a.path, ctx, false); const data = fs.readFileSync(p);
        const meta = { name: a.name || path.basename(p), ...(a.folderId ? { parents: [a.folderId] } : {}) };
        const boundary = 'dsh' + crypto.randomBytes(8).toString('hex');
        const body = Buffer.concat([Buffer.from(`--${boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n${JSON.stringify(meta)}\r\n--${boundary}\r\nContent-Type: application/octet-stream\r\n\r\n`), data, Buffer.from(`\r\n--${boundary}--`)]);
        const j = await g('https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name,webViewLink', { method: 'POST', headers: { 'content-type': `multipart/related; boundary=${boundary}` }, body, timeout: 600000 });
        return j;
      } },
  ];

  return {
    id: which, name, auth: 'oauth', group: 'google',
    configured: () => !!me().refreshToken,
    async status() { const c = client(), m = me(); return m.refreshToken ? { connected: true, account: m.email || '' } : { connected: false, needsClient: !c.clientId, redirectUri: redirectUri() }; },
    async configure(b) { // 保存 OAuth 客户端（Gmail 与 Drive 共用）
      if (!b.clientId) throw Object.assign(new Error('需要 clientId'), { status: 400 });
      v.setConnector('google-client', { clientId: String(b.clientId).trim(), clientSecret: String(b.clientSecret || '').trim() });
      return this.status();
    },
    async authStart() {
      const c = client(); if (!c.clientId) throw Object.assign(new Error('先填 Google OAuth 客户端 ID / 密钥'), { status: 400 });
      const state = crypto.randomBytes(16).toString('hex'); const verifier = crypto.randomBytes(48).toString('base64url');
      const st = { which, verifier, redirectUri: redirectUri(), at: Date.now() };
      pending.set(state, st);
      const u = new URL(G_AUTH);
      u.search = new URLSearchParams({ client_id: c.clientId, redirect_uri: st.redirectUri, response_type: 'code', scope: GOOGLE_SCOPES[which].join(' '), access_type: 'offline', prompt: 'consent', include_granted_scopes: 'true', state, code_challenge: crypto.createHash('sha256').update(verifier).digest('base64url'), code_challenge_method: 'S256' }).toString();
      return { authUrl: u.toString(), redirectUri: st.redirectUri, state };
    },
    async authFinish(b) { // 手机浏览器里授权后，把跳转失败页的地址粘回来
      let code = b.code, state = b.state;
      if (b.redirectUrl) { const u = new URL(String(b.redirectUrl).trim()); code = u.searchParams.get('code'); state = u.searchParams.get('state'); if (u.searchParams.get('error')) throw new Error('Google 返回错误：' + u.searchParams.get('error')); }
      const st = pending.get(state); if (!st || st.which !== which) throw Object.assign(new Error('授权会话已过期或不匹配，请重新发起'), { status: 400 });
      pending.delete(state);
      return exchange(code, st);
    },
    exchange,
    async test() { if (which === 'gmail') { const p = await g(`${GM}/profile`); return { ok: true, account: p.emailAddress, messages: p.messagesTotal }; } const a = await g(`${DR}/about?fields=user(emailAddress),storageQuota`); return { ok: true, account: a.user && a.user.emailAddress, quota: a.storageQuota }; },
    async disconnect() { const m = me(); v.setConnector(which, null); access = null; if (m.refreshToken) { try { await fetch('https://oauth2.googleapis.com/revoke?token=' + encodeURIComponent(m.refreshToken), { method: 'POST' }); } catch (_) {} } },
    tools: () => (which === 'gmail' ? gmailTools : driveTools),
  };
}

// ================= 阿里云盘（开放平台）=================
function aliyundrive(ctx) {
  const v = ctx.vault;
  const me = () => v.connector('aliyundrive') || {};
  let access = null; let qr = null; // { sid, verifier }
  const SCOPES = ['user:base', 'file:all:read', 'file:all:write', 'file:share:write'];
  const post = (p, body, tok) => jfetch(ALI_API + p, { method: 'POST', headers: { 'content-type': 'application/json', ...(tok ? { authorization: 'Bearer ' + tok } : {}) }, body: JSON.stringify(body) });

  async function tokenReq(body) {
    const m = me();
    const j = await post('/oauth/access_token', { client_id: m.clientId, ...(m.clientSecret ? { client_secret: m.clientSecret } : {}), ...body });
    access = { token: j.access_token, exp: Date.now() + (j.expires_in || 7200) * 1000 };
    const cur = me(); v.setConnector('aliyundrive', { ...cur, refreshToken: j.refresh_token || cur.refreshToken });
    return j;
  }
  async function token() {
    if (access && access.exp > Date.now() + 60000) return access.token;
    if (!me().refreshToken) throw new Error('阿里云盘还没有授权');
    await tokenReq({ grant_type: 'refresh_token', refresh_token: me().refreshToken });
    return access.token;
  }
  const api = async (p, body) => post(p, body, await token());
  let driveCache = null;
  async function driveId(kind) {
    if (!driveCache) driveCache = await api('/adrive/v1.0/user/getDriveInfo', {});
    return (kind === 'resource' ? driveCache.resource_drive_id : kind === 'backup' ? driveCache.backup_drive_id : driveCache.default_drive_id) || driveCache.default_drive_id;
  }
  const lite = (f) => ({ file_id: f.file_id, name: f.name, type: f.type, size: f.size, updated_at: f.updated_at, parent_file_id: f.parent_file_id });
  const driveArg = { drive: str('backup（备份盘，默认）| resource（资源库）') };

  return {
    id: 'aliyundrive', name: '阿里云盘', auth: 'qrcode',
    configured: () => !!me().refreshToken,
    async status() { const m = me(); return m.refreshToken ? { connected: true, account: m.nick || '' } : { connected: false, needsClient: !m.clientId }; },
    async configure(b) {
      const cur = me();
      const next = { ...cur, clientId: String(b.clientId || cur.clientId || '').trim(), clientSecret: b.clientSecret != null ? String(b.clientSecret).trim() : (cur.clientSecret || '') };
      if (b.refreshToken) next.refreshToken = String(b.refreshToken).trim();
      if (!next.clientId) throw Object.assign(new Error('需要开放平台 App ID（client_id）'), { status: 400 });
      v.setConnector('aliyundrive', next); access = null; driveCache = null;
      if (b.refreshToken) { await token(); return this.test(); }
      return this.status();
    },
    async authStart() {
      const m = me(); if (!m.clientId) throw Object.assign(new Error('先填阿里云盘开放平台 App ID'), { status: 400 });
      const verifier = crypto.randomBytes(48).toString('base64url').slice(0, 64);
      const body = { client_id: m.clientId, scopes: SCOPES, width: 430, height: 430 };
      if (m.clientSecret) body.client_secret = m.clientSecret; else { body.code_challenge = verifier; body.code_challenge_method = 'plain'; }
      const j = await post('/oauth/authorize/qrcode', body);
      qr = { sid: j.sid, verifier: m.clientSecret ? '' : verifier, at: Date.now() };
      return { qrCodeUrl: j.qrCodeUrl, sid: j.sid, hint: '用阿里云盘 App 扫码（或在手机上打开链接）并确认授权' };
    },
    async authPoll() {
      if (!qr) throw Object.assign(new Error('没有进行中的扫码授权'), { status: 400 });
      const j = await jfetch(`${ALI_API}/oauth/qrcode/${qr.sid}/status`);
      if (j.status === 'LoginSuccess' && j.authCode) {
        await tokenReq({ grant_type: 'authorization_code', code: j.authCode, ...(qr.verifier ? { code_verifier: qr.verifier } : {}) });
        qr = null;
        try { const u = await jfetch(`${ALI_API}/oauth/users/info`, { headers: { authorization: 'Bearer ' + access.token } }); v.setConnector('aliyundrive', { ...me(), nick: u.name || u.nick_name || '' }); } catch (_) {}
        ctx.audit({ kind: 'connector', connector: 'aliyundrive', action: 'authorized' });
        return { status: 'LoginSuccess', connected: true };
      }
      return { status: j.status };
    },
    async test() { const d = await api('/adrive/v1.0/user/getDriveInfo', {}); const sp = await api('/adrive/v1.0/user/getSpaceInfo', {}).catch(() => ({})); return { ok: true, account: d.name || d.user_name || me().nick || '', space: sp.personal_space_info }; },
    async disconnect() { v.setConnector('aliyundrive', { clientId: me().clientId, clientSecret: me().clientSecret }); access = null; driveCache = null; },
    tools: () => [
      { name: 'aliyundrive_list', description: '列目录（parent_file_id 默认 root）', inputSchema: S({ parent_file_id: str(''), limit: num('默认 100'), marker: str('翻页游标'), ...driveArg }), annotations: { readOnlyHint: true },
        handler: async (a) => { const j = await api('/adrive/v1.0/openFile/list', { drive_id: await driveId(a.drive), parent_file_id: a.parent_file_id || 'root', limit: a.limit || 100, ...(a.marker ? { marker: a.marker } : {}), order_by: 'name' }); return { items: (j.items || []).map(lite), next_marker: j.next_marker || '' }; } },
      { name: 'aliyundrive_search', description: '按文件名搜索', inputSchema: S({ name: str('关键词'), limit: num('默认 50'), ...driveArg }, ['name']), annotations: { readOnlyHint: true },
        handler: async (a) => { const j = await api('/adrive/v1.0/openFile/search', { drive_id: await driveId(a.drive), query: `name match "${String(a.name).replace(/"/g, '')}"`, limit: a.limit || 50 }); return (j.items || []).map(lite); } },
      { name: 'aliyundrive_download', description: '下载文件到服务器本地（或只返回临时下载链接）', inputSchema: S({ file_id: str(''), dest: str('服务器保存路径；不填则存到默认下载目录'), urlOnly: bool('只要下载链接'), ...driveArg }, ['file_id']),
        handler: async (a) => {
          const did = await driveId(a.drive);
          const f = await api('/adrive/v1.0/openFile/get', { drive_id: did, file_id: a.file_id });
          const u = await api('/adrive/v1.0/openFile/getDownloadUrl', { drive_id: did, file_id: a.file_id, expire_sec: 900 });
          if (a.urlOnly) return { name: f.name, url: u.url, expiration: u.expiration };
          let dest = a.dest ? safePath(a.dest, ctx, true) : path.join(ctx.downloadDir, f.name);
          if (fs.existsSync(dest) && fs.statSync(dest).isDirectory()) dest = path.join(dest, f.name);
          const r = await fetch(u.url, { headers: { referer: 'https://www.alipan.com/' } }); if (!r.ok) throw new Error('下载失败 HTTP ' + r.status);
          fs.writeFileSync(dest, Buffer.from(await r.arrayBuffer()), { mode: 0o644 }); try { fs.chmodSync(dest, 0o644); } catch (_) {} return { saved: dest, bytes: fs.statSync(dest).size };
        } },
      { name: 'aliyundrive_upload', description: '把服务器本地文件上传到云盘（写操作；单文件分片 ≤ 10GB）', inputSchema: S({ path: str('本地文件路径'), parent_file_id: str('目标文件夹，默认 root'), name: str('可选新文件名'), ...driveArg }, ['path']),
        handler: async (a) => {
          const p = safePath(a.path, ctx, false); const size = fs.statSync(p).size; const did = await driveId(a.drive);
          const PART = 64 * 1024 * 1024; const n = Math.max(1, Math.ceil(size / PART));
          const c = await api('/adrive/v1.0/openFile/create', { drive_id: did, parent_file_id: a.parent_file_id || 'root', name: a.name || path.basename(p), type: 'file', check_name_mode: 'auto_rename', size, part_info_list: Array.from({ length: n }, (_, i) => ({ part_number: i + 1 })) });
          if (c.rapid_upload) return { file_id: c.file_id, name: c.file_name, rapid: true };
          const fd = fs.openSync(p, 'r');
          try {
            for (const part of c.part_info_list) {
              const off = (part.part_number - 1) * PART; const len = Math.min(PART, size - off); const buf = Buffer.alloc(len); fs.readSync(fd, buf, 0, len, off);
              const r = await fetch(part.upload_url, { method: 'PUT', body: buf }); if (!r.ok) throw new Error(`分片 ${part.part_number} 上传失败 HTTP ${r.status}`);
            }
          } finally { fs.closeSync(fd); }
          const done = await api('/adrive/v1.0/openFile/complete', { drive_id: did, file_id: c.file_id, upload_id: c.upload_id });
          return { file_id: done.file_id, name: done.name, size: done.size };
        } },
      { name: 'aliyundrive_share', description: '为文件/文件夹创建分享链接（写操作；需开放平台应用有分享权限）', inputSchema: S({ file_ids: { type: 'array', items: { type: 'string' } }, expiration: str('过期时间 ISO8601，可选，不填永久'), share_pwd: str('提取码，可选'), ...driveArg }, ['file_ids']),
        handler: async (a) => { const j = await api('/adrive/v1.0/openFile/createShare', { drive_id: await driveId(a.drive), file_id_list: a.file_ids, ...(a.expiration ? { expiration: a.expiration } : {}), ...(a.share_pwd ? { share_pwd: a.share_pwd } : {}) }); return { share_url: j.share_url, share_id: j.share_id, share_pwd: j.share_pwd || '' }; } },
    ],
  };
}

function createConnectors(ctx) {
  const list = [github(ctx), gitee(ctx), google(ctx, 'gmail'), google(ctx, 'gdrive'), aliyundrive(ctx)];
  return { list, get: (id) => list.find((c) => c.id === id) };
}

module.exports = { createConnectors, GOOGLE_SCOPES };
