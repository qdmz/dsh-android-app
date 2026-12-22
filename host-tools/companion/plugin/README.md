# dsh-mobile-companion（DSH 插件形态 / plugin form）

DSH 移动端服务器扩展包的纯 Node 部分（凭据库 + `dsh-credentials` MCP、连接器 MCP、终端、Agent 管理 + 多 Agent 协作群），做成 DSH 组合包，不需要 root。
The pure-Node part of the DSH Mobile server package (vault + `dsh-credentials` MCP, connector MCPs, terminal, agents + multi-agent groups) as a DSH bundle — no root needed.

安装 / Install（DSH 网页版「插件」页 / DSH web → Plugins → install by spec）：

```
github:qdmz/dsh-android-app#path:/host-tools/companion/plugin
```

服务只绑 127.0.0.1:8932 / 8933；数据在 `~/.dsh/companion`。1.0.9 起还提供唤醒接口 `/api/dsh-companion/v1/wake`（App 发现扩展包没回应时经移动端插件调用）：插件形态重新起内置服务；服务器上装了一键安装包时插件不另起服务，只以 DSH 用户运行固定命令 `dsh-companion up`。`hub/` 由 `host-tools/companion/build.sh` 从 `host-tools/companion/hub/` 同步，不要直接改。
Services bind 127.0.0.1:8932 / 8933; data in `~/.dsh/companion`. Since 1.0.9 it also offers a wake endpoint `/api/dsh-companion/v1/wake` (called by the app through the mobile plugin when the package doesn't answer): in plugin form it restarts the in-process services; when the one-line package is installed it starts nothing itself and only runs the fixed command `dsh-companion up` as DSH's user. `hub/` is synced from `host-tools/companion/hub/` by `build.sh` — don't edit it here.

完整说明 / Full docs: ../README.md · ../README.en.md
