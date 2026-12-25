# DSH 移动端 · Windows 一键部署（PowerShell）
# 装：Node.js 22 LTS（如缺，经 winget）→ DeepSeek Harness (@deepseek-ai/dsh)
#     → dsh-mobile-plugin → 生成启动脚本 start-dsh-mobile.ps1
# 幂等：重复运行只补缺、升级，不删已有配对与会话（都在 %USERPROFILE%\.dsh）。
# 一行（普通 PowerShell，不需要管理员）：
#   irm https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/scripts/install-windows.ps1 -OutFile $env:TEMP\dsh-install.ps1; powershell -ExecutionPolicy Bypass -File $env:TEMP\dsh-install.ps1
# 用法（普通 PowerShell 即可，不需要管理员）：
#   powershell -ExecutionPolicy Bypass -File .\install-windows.ps1 [-Profile web] [-Port 3080] [-WithDevtools]
# 说明：Companion 扩展包（凭据/终端/Agent 群）是 Linux 服务器服务，Windows 桌面版装不了；
#       桌面版 DSH 已内置终端/Agent 浏览器，核心配对聊天不受影响。
param(
    [string]$Profile = "web",
    [int]$Port = 3080,
    [switch]$WithDevtools
)
$ErrorActionPreference = "Stop"

function Say($m)  { Write-Host "`n==> $m" -ForegroundColor Cyan }
function Warn($m) { Write-Host "!! $m" -ForegroundColor Yellow }
function Die($m)  { Write-Host "失败：$m" -ForegroundColor Red; exit 1 }

function Get-NodeMajor {
    $cmd = Get-Command node -ErrorAction SilentlyContinue
    if (-not $cmd) { return 0 }
    try { return [int]((node -v) -replace '^v(\d+)\..*', '$1') } catch { return 0 }
}

# ---------- 1. Node.js >= 22 ----------
if ((Get-NodeMajor) -ge 22) {
    Say "Node.js 已满足：$(node -v)"
} else {
    Say "安装 Node.js 22 LTS（当前：$(if (Get-Command node -ErrorAction SilentlyContinue) { node -v } else { '未安装' })）"
    if (Get-Command winget -ErrorAction SilentlyContinue) {
        winget install --id OpenJS.NodeJS.LTS -e --accept-source-agreements --accept-package-agreements
        if ($LASTEXITCODE -ne 0) { Die "winget 安装 Node 失败，可手动装 LTS 版：https://nodejs.org" }
        # winget 装完当前窗口 PATH 不刷新，补上默认安装目录
        $env:Path = "$env:ProgramFiles\nodejs;$env:Path"
    } else {
        Die "没有 winget，请手动安装 Node.js >= 22 LTS（https://nodejs.org），重开 PowerShell 后再跑本脚本"
    }
    if ((Get-NodeMajor) -lt 22) { Die "Node 装好但当前窗口还找不到，请重开 PowerShell 再跑本脚本" }
}
if (-not (Get-Command npm -ErrorAction SilentlyContinue)) { Die "找不到 npm，请重装 Node.js（官方包自带 npm）" }

# ---------- 2. DSH 本体 + 移动插件 ----------
Say "安装/升级 DeepSeek Harness（@deepseek-ai/dsh）"
npm i -g @deepseek-ai/dsh
if ($LASTEXITCODE -ne 0) { Die "npm i -g @deepseek-ai/dsh 失败，检查网络/npm registry" }
if (-not (Get-Command dsh -ErrorAction SilentlyContinue)) {
    $npmBin = (npm prefix -g).Trim()
    Warn "dsh 不在 PATH，已临时补上 $npmBin（长期请把该目录加进用户 PATH）"
    $env:Path = "$npmBin;$env:Path"
}

$pluginDir = Join-Path $env:USERPROFILE ".dsh\profiles\$Profile\node_modules\dsh-mobile-plugin"
if (Test-Path $pluginDir) {
    Say "dsh-mobile-plugin 已在 profile「$Profile」，跳过安装（如需升级：dsh plugin --profile $Profile add dsh-mobile-plugin）"
} else {
    Say "把 dsh-mobile-plugin 装进 profile「$Profile」"
    dsh plugin --profile $Profile add dsh-mobile-plugin
    if ($LASTEXITCODE -ne 0) { Die "插件安装失败；确认 dsh 版本与插件同代，网络能访问 npm registry" }
}
if (-not (Test-Path (Join-Path $pluginDir "cordis.patch.yml"))) {
    Warn "没找到 $pluginDir\cordis.patch.yml，启动命令里的 patch 路径可能要按实际调整"
}

# ---------- 3. 启动脚本 ----------
$startPs1 = Join-Path $env:USERPROFILE "start-dsh-mobile.ps1"
Say "生成启动脚本 $startPs1"
@"
# DSH（profile=$Profile，端口 $Port）+ 移动插件。profile 方式启动才有
# 设置服务/插件管理器/热重载；不要改成无头 node host.js。
dsh web --no-open --port $Port ``
  --patch "$pluginDir\cordis.patch.yml" ``
  --patch "$pluginDir\cordis.mobile-host.yml"
"@ | Set-Content -Encoding UTF8 $startPs1

# ---------- 4. 可选：快照/拉取插件 dsh-mobile-devtools（独立插件，与移动插件并存） ----------
# 暂未上 npm / 公开 Release：tgz 先放持久目录 %USERPROFILE%\.dsh\packages\
#（别放临时目录，profile 重装时靠它重装），本脚本从那里取最新一份装进 profile 并核对 bundles 登记。
if ($WithDevtools) {
    $pkgDir = Join-Path $env:USERPROFILE ".dsh\packages"
    $tgz = Get-ChildItem -Path $pkgDir -Filter "dsh-mobile-devtools-*.tgz" -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (-not $tgz) {
        Warn "没找到 $pkgDir\dsh-mobile-devtools-*.tgz：先把插件包放进该目录再重跑本脚本（带 -WithDevtools）。核心配对不受影响。"
    } else {
        Say "把 dsh-mobile-devtools（$($tgz.FullName)）装进 profile「$Profile」"
        dsh plugin --profile $Profile add $tgz.FullName
        if ($LASTEXITCODE -ne 0) {
            Warn "dsh-mobile-devtools 安装失败不影响核心配对，可稍后手动装：dsh plugin --profile $Profile add $($tgz.FullName)"
        } else {
            # 只把包放进 node_modules 不登记 bundles，插件不会被装载——核对登记结果。
            $profilePkg = Join-Path $env:USERPROFILE ".dsh\profiles\$Profile\package.json"
            node -e 'const p=require(process.argv[1]);process.exit(((p.dsh||{}).profile||{}).bundles?.includes("dsh-mobile-devtools")?0:1)' $profilePkg
            if ($LASTEXITCODE -eq 0) {
                Say "dsh-mobile-devtools 已登记进 profile「$Profile」的 bundles，重启 DSH 后手机扩展页刷新即可安装「快照与拉取」"
            } else {
                Warn "dsh-mobile-devtools 未出现在 $profilePkg 的 dsh.profile.bundles 里，插件不会被装载；请在插件管理里确认登记后重启 DSH"
            }
        }
    }
}

# ---------- 完成 ----------
Write-Host @"

==> 部署完成。下一步：
1. 启动 DSH：  powershell -ExecutionPolicy Bypass -File "$startPs1"
   想开机自启：把上面命令做成快捷方式放进「启动」文件夹（Win+R 输入 shell:startup），
   或用任务计划程序建一个登录触发的任务。
2. 浏览器打开 http://127.0.0.1:$Port ，在「移动端」插件面板打开远程控制，
   配好中转地址或局域网直连，面板会显示配对二维码。
   局域网直连时 Windows 防火墙可能弹窗，允许专用网络即可；不要把端口直接暴露公网。
3. 手机装「DSH 移动端」App（GitHub Releases），扫码配对；
   二维码截图在相册里时，App 配对页点「从相册导入配对码」；
   也可复制 dshpair:// 邀请文本粘贴配对。一张码只能用一次。
4. 模型渠道 API Key 写在 %USERPROFILE%\.dsh\.env（如 OFM_<渠道ID大写>_KEY=...），改完重启 DSH。
   Key 不要发到聊天/截图里。
5. 可选快照/拉取插件 dsh-mobile-devtools：tgz 放 %USERPROFILE%\.dsh\packages\ 后重跑本脚本
   带 -WithDevtools（或手动 dsh plugin --profile $Profile add <tgz>），重启 DSH 后
   手机扩展页刷新安装「快照与拉取」。
"@
