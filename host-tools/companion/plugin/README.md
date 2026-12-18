# dsh-mobile-companion（DSH 插件形态 / plugin form）

DSH 移动端服务器扩展包的纯 Node 部分（凭据库 + `dsh-credentials` MCP、连接器 MCP、终端、Agent 管理 + 多 Agent 协作群），做成 DSH 组合包，不需要 root。
The pure-Node part of the DSH Mobile server package (vault + `dsh-credentials` MCP, connector MCPs, terminal, agents + multi-agent groups) as a DSH bundle — no root needed.

安装 / Install（DSH 网页版「插件」页 / DSH web → Plugins → install by spec）：

```
github:qdmz/dsh-android-app#path:/host-tools/companion/plugin
```

服务只绑 127.0.0.1:8932 / 8933；数据在 `~/.dsh/companion`；一键安装包已在运行时本插件不重复启动。`hub/` 由 `host-tools/companion/build.sh` 从 `host-tools/companion/hub/` 同步，不要直接改。
Services bind 127.0.0.1:8932 / 8933; data in `~/.dsh/companion`; stays idle if the one-line package is already running. `hub/` is synced from `host-tools/companion/hub/` by `build.sh` — don't edit it here.

完整说明 / Full docs: ../README.md · ../README.en.md
