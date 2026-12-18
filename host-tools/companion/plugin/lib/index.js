// dsh-mobile-companion · DSH 插件形态
// 在 DSH 宿主进程里起 companion（凭据库 + MCP、连接器 MCP、PTY 终端、Agent 管理 + 协作群），全部只监听 127.0.0.1。
// 与一键安装包功能相同；区别：这里所有东西都以 DSH 的系统用户运行（凭据库密钥与 agent 同一用户，隔离弱于一键包）。
// 如果一键安装包已经在跑（8932 端口被占），本插件不再重复启动。
import { createRequire } from 'node:module'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import crypto from 'node:crypto'
import net from 'node:net'

const require = createRequire(import.meta.url)
export const name = 'dsh-mobile-companion'

function portBusy(port) {
  return new Promise((resolve) => {
    const s = net.connect(port, '127.0.0.1')
    s.setTimeout(600)
    s.on('connect', () => { s.destroy(); resolve(true) })
    s.on('error', () => resolve(false))
    s.on('timeout', () => { s.destroy(); resolve(false) })
  })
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
  const log = (...a) => { try { (ctx.logger ? ctx.logger('companion') : console).info(...a) } catch { console.log('[companion]', ...a) } }

  const start = async () => {
    if (await portBusy(hubPort)) { log(`127.0.0.1:${hubPort} 已有服务（多半是一键安装包），插件形态不重复启动`); return }
    fs.mkdirSync(dataDir, { recursive: true, mode: 0o700 })
    let secret = ''
    if (modules.includes('terminal')) {
      const f = path.join(dataDir, 'terminal.secret')
      if (!fs.existsSync(f)) fs.writeFileSync(f, crypto.randomBytes(32).toString('base64url'), { mode: 0o600 })
      secret = fs.readFileSync(f, 'utf8').trim()
    }
    const { startCompanion } = require('../hub/companion.cjs')
    const c = startCompanion({ dataDir, modules, hubPort, termPort, mode: 'plugin', terminalSecret: secret, cdpPort: +(config.cdpPort || 9222), dshBin, log })
    await c.start()
    if (stopped) { await c.stop(); return }
    inst = c
  }
  const p = start().catch((e) => log('启动失败：' + (e && e.message)))
  const cleanup = () => { stopped = true; p.finally(() => inst && inst.stop()) }
  if (typeof ctx.effect === 'function') ctx.effect(() => cleanup, 'dsh-mobile-companion: servers')
  else if (typeof ctx.on === 'function') ctx.on('dispose', cleanup)
}
