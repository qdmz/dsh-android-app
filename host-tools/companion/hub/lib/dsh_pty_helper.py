#!/usr/bin/env python3
# DSH companion 终端的 PTY 助手（只用 Python 标准库，免编译 node-pty）。
# stdin  → 写入 PTY；PTY 输出 → stdout；fd 3 收控制行 "R <rows> <cols>\n" 调整窗口大小。
import os, pty, sys, select, signal, fcntl, termios, struct

shell = os.environ.get('COMPANION_SHELL') or os.environ.get('SHELL') or '/bin/bash'
rows, cols = int(os.environ.get('ROWS', '30')), int(os.environ.get('COLS', '100'))
pid, fd = pty.fork()
if pid == 0:
    os.environ['TERM'] = 'xterm-256color'
    os.environ.setdefault('LANG', 'C.UTF-8')
    try:
        os.chdir(os.environ.get('HOME') or '/')
    except Exception:
        pass
    # 不把 node 的控制管道 / systemd 交来的监听套接字（socket 激活）带进用户的 shell
    os.closerange(3, 1024)
    os.execvp(shell, [shell, '-l'])

def setsize(r, c):
    try:
        fcntl.ioctl(fd, termios.TIOCSWINSZ, struct.pack('HHHH', r, c, 0, 0))
        os.kill(pid, signal.SIGWINCH)
    except Exception:
        pass

setsize(rows, cols)
ctl = 3
try:
    os.fstat(ctl)
except OSError:
    ctl = None
cbuf = b''
fds = [fd, 0] + ([ctl] if ctl is not None else [])
while True:
    try:
        r, _, _ = select.select(fds, [], [])
    except InterruptedError:
        continue
    if fd in r:
        try:
            data = os.read(fd, 65536)
        except OSError:
            break
        if not data:
            break
        os.write(1, data)
    if 0 in r:
        data = os.read(0, 65536)
        if not data:
            break
        os.write(fd, data)
    if ctl is not None and ctl in r:
        data = os.read(ctl, 4096)
        if not data:
            fds.remove(ctl); ctl = None
        else:
            cbuf += data
            while b'\n' in cbuf:
                line, cbuf = cbuf.split(b'\n', 1)
                p = line.split()
                if len(p) == 3 and p[0] == b'R':
                    setsize(int(p[1]), int(p[2]))
try:
    os.kill(pid, signal.SIGHUP)
except Exception:
    pass
_, st = os.waitpid(pid, 0)
sys.exit(os.waitstatus_to_exitcode(st) if hasattr(os, 'waitstatus_to_exitcode') else 0)
