// dsh-mobile-companion · DSH 插件形态
// 在 DSH 宿主进程里起 companion（凭据库 + MCP、连接器 MCP、PTY 终端、Agent 管理 + 协作群），全部只监听 127.0.0.1。
// 与一键安装包功能相同；区别：这里所有东西都以 DSH 的系统用户运行（凭据库密钥与 agent 同一用户，隔离弱于一键包）。
//
// 1.0.9 起它还是「唤醒器」：在宿主网页端口上登记 /api/dsh-companion/v1/wake（只认已登录 / 配好对的手机，经移动端插件的
// extension/data 通道访问，服务名 dsh-mobile-companion）。App 发现扩展包没回应时先调它：
//   - 插件形态：内置 companion 没在跑（启动失败 / 被关）就重新起；
//   - 服务器上装了一键安装包（/etc/dsh-companion 或 ~/.config/dsh-companion 有配置）：插件不另起一套（免得出现第二个凭据库），
//     只以 DSH 的用户身份运行固定命令 `<安装目录>/bin/dsh-companion up`（系统服务靠 socket 激活、用户服务 systemctl --user、
//     后台进程模式直接起进程）。不接受任何参数、不执行别的命令。
import { createRequire } from 'node:module'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import crypto from 'node:crypto'
import net from 'node:net'
import { execFile } from 'node:child_process'

const require = createRequire(import.meta.url)
export const name = 'dsh-mobile-companion'
const VERSION = JSON.parse(fs.readFileSync(new URL('../package.json', import.meta.url), 'utf8')).version
export const WAKE_BASE = '/api/dsh-companion' // 前缀路由不能带尾斜杠
const WAKE_MIN_INTERVAL_MS = 4000

function portBusy(port) {
  return new Promise((resolve) => {
    const s = net.connect(port, '127.0.0.1')
    s.setTimeout(600)
    s.on('connect', () => { s.destroy(); resolve(true) })
    s.on('error', () => resolve(false))
    s.on('timeout', () => { s.destroy(); resolve(false) })
  })
}

function healthy(port, timeoutMs = 2500) {
  return new Promise((resolve) => {
    const http = require('node:http')
    const rq = http.request({ host: '127.0.0.1', port, path: '/healthz', method: 'GET', timeout: timeoutMs }, (r) => { r.resume(); r.on('end', () => resolve(r.statusCode === 200)) })
    rq.on('timeout', () => { rq.destroy(); resolve(false) })
    rq.on('error', () => resolve(false))
    rq.end()
  })
}

/** 一键安装包的配置（root：/etc/dsh-companion；非 root：~/.config/dsh-companion）。返回 { confDir, prefix, bin, system } 或 null。 */
export function findStandalone(env = process.env, home = os.homedir()) {
  const dirs = [env.COMPANION_CONF_DIR, '/etc/dsh-companion', path.join(home, '.config', 'dsh-companion')].filter(Boolean)
  for (const confDir of dirs) {
    const f = path.join(confDir, 'config.env')
    let text
    try { text = fs.readFileSync(f, 'utf8') } catch { continue }
    const get = (k) => (text.match(new RegExp(`^${k}=(.*)$`, 'm')) || [])[1] || ''
    const prefix = get('COMPANION_PREFIX').trim()
    if (!prefix) continue
    const bin = path.join(prefix, 'bin', 'dsh-companion')
    return { confDir, prefix, bin, system: get('COMPANION_SYSTEM').trim() === '1', version: get('COMPANION_VERSION').trim(), port: +(get('COMPANION_PORT').trim() || 8932) }
  }
  return null
}

/** 运行固定的 `dsh-companion up`（不拼接任何外部输入）。 */
function runUp(bin, timeoutMs = 30000) {
  return new Promise((resolve) => {
    if (!fs.existsSync(bin)) return resolve({ ok: false, code: 'no-cli', output: `${bin} 不存在` })
    execFile(bin, ['up', '--wait', '15'], { timeout: timeoutMs, env: { ...process.env, LISTEN_FDS: '', LISTEN_PID: '' }, maxBuffer: 256 * 1024 }, (err, stdout, stderr) => {
      const output = (String(stdout || '') + String(stderr || '')).slice(-4000)
      resolve({ ok: !err, code: err ? (err.killed ? 'timeout' : `exit-${err.code ?? '?'}`) : 'ok', output })
    })
  })
}

function sendJson(res, code, body) {
  const buf = Buffer.from(JSON.stringify(body))
  res.writeHead(code, { 'content-type': 'application/json; charset=utf-8', 'content-length': buf.length, 'cache-control': 'no-store' })
  res.end(buf)
}

function pathOf(u) {
  if (!u) return ''
  if (typeof u === 'object' && 'pathname' in u) return u.pathname
  try { return new URL(String(u), 'http://x').pathname } catch { return String(u) }
}

export function apply(ctx, config = {}) {
  const dshHome = process.env.DSH_HOME || path.join(os.homedir(), '.dsh')
  const dataDir = config.dataDir || path.join(dshHome, 'companion')
  const modules = config.modules || ['credentials', 'connectors', 'terminal', 'agents']
  // DSH 成员（协作群）：用宿主自己的 bin.js 跑 `dsh headless`（PATH 里多半没有 dsh 命令）
  const dshBin = config.dshBin || (process.argv[1] && /bin\.[cm]?js$/.test(process.argv[1]) && /dsh/.test(process.argv[1]) ? process.argv[1] : '')
  const hubPort = +(config.port || 8932)
  const termPort = +(config.terminalPort || 8933)
  let inst = null
  let stopped = false
  let lastError = ''
  let role = 'starting' // plugin（本进程跑 companion）| waker（一键安装包在管，插件只负责唤醒）| idle
  const log = (...a) => { try { (ctx.logger ? ctx.logger('companion') : console).info(...a) } catch { console.log('[companion]', ...a) } }

  const startInline = async () => {
    if (inst || stopped) return
    if (await portBusy(hubPort)) { role = 'idle'; log(`127.0.0.1:${hubPort} 已有服务，插件形态不重复启动`); return }
    fs.mkdirSync(dataDir, { recursive: true, mode: 0o700 })
    let secret = ''
    if (modules.includes('terminal')) {
      const f = path.join(dataDir, 'terminal.secret')
      if (!fs.existsSync(f)) fs.writeFileSync(f, crypto.randomBytes(32).toString('base64url'), { mode: 0o600 })
      secret = fs.readFileSync(f, 'utf8').trim()
    }
    const { startCompanion } = require('../hub/companion.cjs')
    const c = startCompanion({ dataDir, modules, hubPort, termPort, mode: 'plugin', terminalSecret: secret, cdpPort: +(config.cdpPort || 9222), dshBin, log })
    try { await c.start() } catch (e) { try { await c.stop() } catch {} ; throw e }
    if (stopped) { await c.stop(); return }
    inst = c; role = 'plugin'; lastError = ''
  }

  const start = async () => {
    // 服务器上装了一键安装包：由它（systemd / cron）负责，插件只当唤醒器，绝不另起第二套凭据库
    if (findStandalone() && !config.forceInline) { role = 'waker'; log('检测到一键安装包，插件只提供唤醒接口'); return }
    await startInline()
  }
  const p = start().catch((e) => { lastError = String(e && e.message || e); role = 'plugin'; log('启动失败：' + lastError) })
  const cleanup = () => { stopped = true; p.finally(() => inst && inst.stop()) }
  if (typeof ctx.effect === 'function') ctx.effect(() => cleanup, 'dsh-mobile-companion: servers')
  else if (typeof ctx.on === 'function') ctx.on('dispose', cleanup)

  // ---------- 唤醒接口 ----------
  let waking = null
  let lastWake = 0
  async function wake() {
    const sa = findStandalone()
    if (sa && !inst) {
      const r = await runUp(sa.bin)
      return { mode: 'standalone', system: sa.system, ran: `${sa.bin} up`, ...r, hubUp: await healthy(sa.port) }
    }
    if (inst) {
      if (await healthy(hubPort)) return { mode: 'plugin', ok: true, code: 'already-up' }
      try { await inst.stop() } catch {}
      inst = null
    }
    try { await startInline() } catch (e) { lastError = String(e && e.message || e) }
    const ok = !!inst && await healthy(hubPort)
    return { mode: 'plugin', ok, code: ok ? 'started' : (role === 'idle' ? 'port-busy' : 'start-failed'), ...(lastError ? { error: lastError } : {}) }
  }
  async function info() {
    const sa = findStandalone()
    const port = sa && !inst ? sa.port : hubPort
    return {
      ok: true, service: 'dsh-mobile-companion-wake', version: VERSION, role,
      standalone: sa ? { confDir: sa.confDir, system: sa.system, version: sa.version } : null,
      hubUp: await healthy(port), browserInstalled: fs.existsSync('/etc/dsh-browser/config.env'), ...(lastError ? { error: lastError } : {}),
    }
  }
  const handler = async (req, res) => {
    const p = pathOf(req.url)
    if (p === `${WAKE_BASE}/v1/wake` && req.method === 'GET') return sendJson(res, 200, await info())
    if (p === `${WAKE_BASE}/v1/wake` && req.method === 'POST') {
      const now = Date.now()
      if (!waking) {
        if (now - lastWake < WAKE_MIN_INTERVAL_MS) return sendJson(res, 200, { ok: true, code: 'recent', ...(await info()) })
        lastWake = now
        waking = wake().finally(() => { waking = null })
      }
      const r = await waking
      return sendJson(res, 200, { ...(await info()), ...r })
    }
    return sendJson(res, 404, { ok: false, error: { code: 'not-found' } })
  }
  // webServer 是可选的：有就登记（不写进 inject，免得没有 webServer 的宿主上整个插件 pending）
  let tries = 0
  const tryRegister = () => {
    if (stopped) return
    let ws = null
    try { ws = typeof ctx.get === 'function' ? ctx.get('webServer') : null } catch { ws = null }
    if (ws && typeof ws.register === 'function') {
      const reg = () => ws.register({ kind: 'prefix', path: WAKE_BASE, auth: () => 'required', handler })
      if (typeof ctx.effect === 'function') ctx.effect(reg, 'dsh-mobile-companion: wake route'); else reg()
      log('唤醒接口已登记：' + WAKE_BASE + '/v1/wake')
      return
    }
    if (++tries <= 30) { const t = setTimeout(tryRegister, 2000); t.unref?.() }
  }
  tryRegister()
}
