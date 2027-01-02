package com.qdmz.dsh.desktop

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 桌面版服务器浏览器的内置画面（v0.3.0）：极简 RFB（VNC）客户端，经服务器浏览器查看页服务的 /websockify
 * （WebSocket ⇄ 127.0.0.1:5900，x11vnc / Xvnc）收发 RFB 字节；查看页 6080 端口经 DSH 加密预览管道映射到本机。
 *
 * 支持：RFB 3.3 / 3.7 / 3.8；安全类型 None 与 VNC 密码（DES 质询）；编码 ZRLE、CopyRect、Raw、DesktopSize 伪编码；
 * 32 位真彩色（小端，R<<16 | G<<8 | B，正好是 BufferedImage TYPE_INT_RGB 的像素值）；鼠标（左中右键、滚轮）、键盘（X11 keysym）。
 */
class VncClient(
    private val wsUrl: String,
    private val password: String?,
    private val onState: (State, String) -> Unit,
    private val onFrame: () -> Unit,
) {
    enum class State { Connecting, Connected, NeedPassword, Failed, Closed }

    @Volatile var image: BufferedImage = BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB); private set
    @Volatile var desktopName = ""; private set
    @Volatile var lastCutText = ""; private set
    val lock = Any()

    private val http = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(25, TimeUnit.SECONDS).build()
    private val queue = LinkedBlockingQueue<ByteArray>()
    @Volatile private var ws: WebSocket? = null
    @Volatile private var closed = false
    private var inflater = Inflater()

    private val input = object : InputStream() {
        private var cur: ByteArray? = null
        private var pos = 0
        override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) <= 0) -1 else (b[0].toInt() and 0xff) }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            var c = cur
            while (c == null || pos >= c.size) {
                c = queue.take()
                if (c.isEmpty()) { queue.put(c); return -1 }
                cur = c; pos = 0
            }
            val n = minOf(len, c.size - pos)
            System.arraycopy(c, pos, b, off, n); pos += n
            return n
        }
    }
    private val din = DataInputStream(input)

    fun start() {
        onState(State.Connecting, "")
        ws = http.newWebSocket(Request.Builder().url(wsUrl).header("Sec-WebSocket-Protocol", "binary").build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Thread({ runProtocol() }, "dsh-vnc").apply { isDaemon = true; start() }
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) { if (bytes.size > 0) queue.put(bytes.toByteArray()) }
            override fun onMessage(webSocket: WebSocket, text: String) { queue.put(text.toByteArray(Charsets.ISO_8859_1)) }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { closedLatch.countDown(); endStream() }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                closedLatch.countDown()
                if (!closed) onState(State.Failed, t.message ?: t.javaClass.simpleName)
                endStream()
            }
        })
    }

    private fun endStream() { queue.put(ByteArray(0)) }

    fun close() {
        if (closed) return
        closed = true
        val w = ws
        // 先发关闭帧；对端（websockify / 代理）不回关闭帧时 OkHttp 要等 60 秒才断 TCP，
        // 所以最多等 CLOSE_GRACE_MS 就直接断开，避免每关一次画面留一条半关连接。
        if (w != null && !w.close(1000, null)) { w.cancel(); closedLatch.countDown() }
        else if (w != null) Thread({ if (!closedLatch.await(CLOSE_GRACE_MS, TimeUnit.MILLISECONDS)) { w.cancel(); closedLatch.countDown() } }, "dsh-vnc-close").apply { isDaemon = true; start() }
        endStream()
        http.dispatcher.executorService.shutdown()
    }

    private val closedLatch = java.util.concurrent.CountDownLatch(1)

    /** 连接（TCP）已经结束：收到对端关闭帧、出错，或 close() 宽限期满后被断开。 */
    fun awaitDisconnected(ms: Long): Boolean = closedLatch.await(ms, TimeUnit.MILLISECONDS)

    private fun send(b: ByteArray) { ws?.send(b.toByteString()) }

    // ---------- 握手 + 消息循环 ----------
    private fun runProtocol() {
        try {
            val ver = ByteArray(12).also { din.readFully(it) }.toString(Charsets.US_ASCII)
            if (!ver.startsWith("RFB ")) throw IllegalStateException("not an RFB server: ${ver.trim()}")
            val minor = ver.substring(8, 11).toIntOrNull() ?: 3
            val useMinor = if (minor >= 8) 8 else if (minor == 7) 7 else 3
            send("RFB 003.00$useMinor\n".toByteArray(Charsets.US_ASCII))
            val secType: Int
            if (useMinor == 3) {
                secType = din.readInt()
                if (secType == 0) throw IllegalStateException(readReason())
            } else {
                val n = din.readUnsignedByte()
                if (n == 0) throw IllegalStateException(readReason())
                val types = (0 until n).map { din.readUnsignedByte() }
                secType = when {
                    1 in types -> 1
                    2 in types && password != null -> 2
                    2 in types -> { onState(State.NeedPassword, ""); close(); return }
                    else -> throw IllegalStateException("unsupported security types $types")
                }
                send(byteArrayOf(secType.toByte()))
            }
            if (secType == 2) {
                if (password == null) { onState(State.NeedPassword, ""); close(); return }
                val challenge = ByteArray(16).also { din.readFully(it) }
                send(vncAuthResponse(password, challenge))
            }
            if (secType == 2 || useMinor == 8) {
                val r = din.readInt()
                if (r != 0) {
                    val reason = if (useMinor == 8) readReason() else "authentication failed"
                    if (secType == 2) { onState(State.NeedPassword, reason); close(); return }
                    throw IllegalStateException(reason)
                }
            }
            send(byteArrayOf(1)) // ClientInit shared
            val w = din.readUnsignedShort(); val h = din.readUnsignedShort()
            din.skipBytes(16)
            desktopName = readString()
            resize(w, h)
            send(setPixelFormat())
            send(setEncodings(intArrayOf(16, 1, 0, -223)))
            send(fbRequest(false, 0, 0, w, h))
            onState(State.Connected, desktopName)
            while (!closed) {
                when (val t = din.readUnsignedByte()) {
                    0 -> { readUpdate(); onFrame(); val img = image; send(fbRequest(true, 0, 0, img.width, img.height)) }
                    1 -> { din.skipBytes(3); val n = din.readUnsignedShort(); din.skipBytes(n * 6) }
                    2 -> {}
                    3 -> { din.skipBytes(3); val len = din.readInt(); val b = ByteArray(len); din.readFully(b); lastCutText = String(b, Charsets.ISO_8859_1) }
                    else -> throw IllegalStateException("unknown server message $t")
                }
            }
        } catch (e: EOFException) {
            if (!closed) onState(State.Failed, "connection closed")
        } catch (e: Exception) {
            if (!closed) onState(State.Failed, e.message ?: e.javaClass.simpleName)
        } finally {
            if (closed) onState(State.Closed, "")
        }
    }

    private fun readReason(): String = try { readString() } catch (_: Exception) { "refused" }
    private fun readString(): String { val n = din.readInt(); val b = ByteArray(n.coerceIn(0, 1 shl 20)); din.readFully(b); return String(b, Charsets.UTF_8) }

    private fun resize(w: Int, h: Int) = synchronized(lock) {
        if (image.width == w && image.height == h) return@synchronized
        image = BufferedImage(w.coerceAtLeast(1), h.coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
    }

    private fun pixels(): IntArray = (image.raster.dataBuffer as DataBufferInt).data

    private fun readUpdate() {
        din.skipBytes(1)
        val n = din.readUnsignedShort()
        repeat(n) {
            val x = din.readUnsignedShort(); val y = din.readUnsignedShort(); val w = din.readUnsignedShort(); val h = din.readUnsignedShort()
            when (val enc = din.readInt()) {
                0 -> { val b = ByteArray(w * h * 4); din.readFully(b); synchronized(lock) { blitRaw(b, x, y, w, h) } }
                1 -> { val sx = din.readUnsignedShort(); val sy = din.readUnsignedShort(); synchronized(lock) { copyRect(sx, sy, x, y, w, h) } }
                16 -> { val len = din.readInt(); val b = ByteArray(len); din.readFully(b); synchronized(lock) { zrle(b, x, y, w, h) } }
                -223 -> resize(w, h)
                else -> throw IllegalStateException("unexpected encoding $enc")
            }
        }
    }

    private fun blitRaw(b: ByteArray, x: Int, y: Int, w: Int, h: Int) {
        val img = image; val px = pixels(); val iw = img.width
        var i = 0
        for (r in 0 until h) {
            val yy = y + r; if (yy >= img.height) { i += w * 4; continue }
            for (c in 0 until w) {
                val xx = x + c
                if (xx < iw) px[yy * iw + xx] = (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8) or ((b[i + 2].toInt() and 0xff) shl 16)
                i += 4
            }
        }
    }

    private fun copyRect(sx: Int, sy: Int, x: Int, y: Int, w: Int, h: Int) {
        val img = image; val px = pixels(); val iw = img.width
        val tmp = IntArray(w * h)
        for (r in 0 until h) for (c in 0 until w) { val yy = sy + r; val xx = sx + c; if (yy < img.height && xx < iw) tmp[r * w + c] = px[yy * iw + xx] }
        for (r in 0 until h) for (c in 0 until w) { val yy = y + r; val xx = x + c; if (yy < img.height && xx < iw) px[yy * iw + xx] = tmp[r * w + c] }
    }

    // ---------- ZRLE（RFC 6143 §7.7.6）：zlib 流贯穿整条连接，每个矩形一段 ----------
    private var zbuf = ByteArray(0); private var zpos = 0; private var zlen = 0

    private fun zrle(data: ByteArray, x: Int, y: Int, w: Int, h: Int) {
        inflater.setInput(data)
        val out = ByteArrayOutputStream(data.size * 4)
        val tmp = ByteArray(65536)
        while (true) {
            val n = inflater.inflate(tmp)
            if (n > 0) out.write(tmp, 0, n)
            if (n == 0) {
                if (inflater.needsInput() || inflater.finished()) break
                if (inflater.needsDictionary()) throw java.io.IOException("ZRLE: zlib stream needs a preset dictionary")
            }
        }
        zbuf = out.toByteArray(); zpos = 0; zlen = zbuf.size
        val img = image; val px = pixels(); val iw = img.width; val ih = img.height
        val tile = IntArray(64 * 64)
        var ty = 0
        while (ty < h) {
            val th = minOf(64, h - ty)
            var tx = 0
            while (tx < w) {
                val tw = minOf(64, w - tx)
                decodeTile(tile, tw, th)
                for (r in 0 until th) { val yy = y + ty + r; if (yy >= ih) continue
                    for (c in 0 until tw) { val xx = x + tx + c; if (xx < iw) px[yy * iw + xx] = tile[r * tw + c] } }
                tx += 64
            }
            ty += 64
        }
    }

    private fun zb(): Int { if (zpos >= zlen) throw IllegalStateException("ZRLE data truncated"); return zbuf[zpos++].toInt() and 0xff }
    private fun cpixel(): Int { val b0 = zb(); val b1 = zb(); val b2 = zb(); return b0 or (b1 shl 8) or (b2 shl 16) }
    private fun runLength(): Int { var len = 1; var b: Int; do { b = zb(); len += b } while (b == 255); return len }

    private fun decodeTile(t: IntArray, tw: Int, th: Int) {
        val n = tw * th
        val sub = zb()
        when {
            sub == 0 -> for (i in 0 until n) t[i] = cpixel()
            sub == 1 -> { val p = cpixel(); for (i in 0 until n) t[i] = p }
            sub in 2..16 -> {
                val pal = IntArray(sub) { cpixel() }
                val bits = if (sub == 2) 1 else if (sub <= 4) 2 else 4
                val mask = (1 shl bits) - 1
                for (r in 0 until th) {
                    var byte = 0; var left = 0
                    for (c in 0 until tw) {
                        if (left == 0) { byte = zb(); left = 8 }
                        left -= bits
                        t[r * tw + c] = pal[(byte shr left) and mask]
                    }
                }
            }
            sub == 128 -> { var i = 0; while (i < n) { val p = cpixel(); val len = runLength(); repeat(len) { if (i < n) t[i++] = p } } }
            sub >= 130 -> {
                val pal = IntArray(sub - 128) { cpixel() }
                var i = 0
                while (i < n) {
                    val idx = zb()
                    if (idx and 128 != 0) { val p = pal[idx and 127]; val len = runLength(); repeat(len) { if (i < n) t[i++] = p } }
                    else t[i++] = pal[idx]
                }
            }
            else -> throw IllegalStateException("bad ZRLE subencoding $sub")
        }
    }

    // ---------- 客户端 → 服务器 ----------
    private fun setPixelFormat(): ByteArray = byteArrayOf(0, 0, 0, 0, 32, 24, 0, 1, 0, 255.toByte(), 0, 255.toByte(), 0, 255.toByte(), 16, 8, 0, 0, 0, 0)

    private fun setEncodings(encs: IntArray): ByteArray {
        val b = java.nio.ByteBuffer.allocate(4 + encs.size * 4)
        b.put(2); b.put(0); b.putShort(encs.size.toShort()); encs.forEach { b.putInt(it) }
        return b.array()
    }

    private fun fbRequest(incremental: Boolean, x: Int, y: Int, w: Int, h: Int): ByteArray =
        java.nio.ByteBuffer.allocate(10).put(3).put(if (incremental) 1 else 0).putShort(x.toShort()).putShort(y.toShort()).putShort(w.toShort()).putShort(h.toShort()).array()

    /** 鼠标：mask 位 1 左、2 中、4 右、8 滚轮上、16 滚轮下。 */
    fun pointer(x: Int, y: Int, mask: Int) {
        val img = image
        send(java.nio.ByteBuffer.allocate(6).put(5).put(mask.toByte()).putShort(x.coerceIn(0, img.width - 1).toShort()).putShort(y.coerceIn(0, img.height - 1).toShort()).array())
    }

    fun key(keysym: Int, down: Boolean) {
        send(java.nio.ByteBuffer.allocate(8).put(4).put(if (down) 1 else 0).putShort(0).putInt(keysym).array())
    }

    fun clientCut(text: String) {
        val b = text.toByteArray(Charsets.ISO_8859_1)
        send(java.nio.ByteBuffer.allocate(8 + b.size).put(6).put(0).put(0).put(0).putInt(b.size).put(b).array())
    }

    companion object {
        /** close() 后等对端回关闭帧的最长时间，超时直接断 TCP。 */
        const val CLOSE_GRACE_MS = 1500L

        /** VNC 密码质询：密码取前 8 字节、每字节位序反转作 DES 密钥，ECB 加密 16 字节质询。 */
        fun vncAuthResponse(password: String, challenge: ByteArray): ByteArray {
            val key = ByteArray(8)
            val pw = password.toByteArray(Charsets.ISO_8859_1)
            for (i in 0 until 8) key[i] = if (i < pw.size) reverseBits(pw[i]) else 0
            val c = Cipher.getInstance("DES/ECB/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "DES"))
            return c.doFinal(challenge)
        }
        private fun reverseBits(b: Byte): Byte { var v = b.toInt() and 0xff; var r = 0; repeat(8) { r = (r shl 1) or (v and 1); v = v shr 1 }; return r.toByte() }

        /** 字符 → X11 keysym（Latin-1 直接用码点，其它 Unicode 用 0x01000000 + 码点）。 */
        fun keysymForChar(cp: Int): Int = if (cp in 0x20..0xff) cp else 0x01000000 or cp
    }
}
