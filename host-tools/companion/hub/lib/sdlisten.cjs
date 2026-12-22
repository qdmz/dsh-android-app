'use strict';
// systemd socket 激活（companion 1.0.9）：.socket 单元在 127.0.0.1:<端口> 上先监听，第一条连接进来时 systemd 才把服务拉起，
// 并把监听套接字作为 fd 3、4…（LISTEN_FDS / LISTEN_PID / LISTEN_FDNAMES）交给进程。这里接管它；
// 不是 socket 激活启动的（手动运行、后台进程、插件形态）就照常自己 listen。
// 模块加载时读一次并从环境里删掉，免得 agent / 终端的子进程误以为自己也是被激活的。

let inherited = null;
(function read() {
  const env = process.env;
  const n = parseInt(env.LISTEN_FDS || '', 10);
  const pid = parseInt(env.LISTEN_PID || '', 10);
  if (n > 0 && pid === process.pid) {
    const names = (env.LISTEN_FDNAMES || '').split(':');
    inherited = [];
    for (let i = 0; i < n; i++) inherited.push({ fd: 3 + i, name: names[i] || '', used: false });
  }
  delete env.LISTEN_FDS; delete env.LISTEN_PID; delete env.LISTEN_FDNAMES;
})();

/**
 * 取一个 systemd 交来的监听 fd：先按名字（.socket 的 FileDescriptorName=）找，找不到且只剩一个没用过的就用它。
 * 返回 null = 没有（照常自己 listen）。
 */
function takeFd(name) {
  if (!inherited) return null;
  let e = name ? inherited.find((x) => !x.used && x.name === name) : null;
  if (!e) { const free = inherited.filter((x) => !x.used); if (free.length === 1) e = free[0]; }
  if (!e) return null;
  e.used = true;
  return e.fd;
}

/** 把 server 挂到 systemd 交来的 fd 上（有的话），否则 listen(port, host)。cb(err, how) */
function listenSd(server, { name, port, host }, cb) {
  const fd = takeFd(name);
  const done = (how) => () => cb && cb(null, how);
  server.once('error', (e) => cb && cb(e));
  if (fd != null) server.listen({ fd }, done(`systemd socket fd ${fd}`));
  else server.listen(port, host, done(`${host}:${port}`));
}

function activated() { return !!inherited; }

module.exports = { takeFd, listenSd, activated };
