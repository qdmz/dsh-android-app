package com.qdmz.dsh.desktop

import androidx.compose.runtime.mutableStateListOf
import com.qdmz.dsh.core.ApiError
import com.qdmz.dsh.core.DshApi
import com.qdmz.dsh.core.PreviewProxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 桌面版「端口映射」：经契约 /preview 加密字节管道，把宿主电脑上的 host:port 映射到本机 127.0.0.1 的一个端口，
 * 然后交给系统浏览器打开（替代安卓的内置 WebView 浏览器 / 服务器浏览器查看页 / 终端页）。
 * 映射在本程序运行期间一直保留，切换宿主或手动关闭时断开。
 */
object DeskTunnels {
    class Tunnel(val key: String, val label: String, val proxy: PreviewProxy, val instanceId: String) {
        val localPort: Int get() = proxy.localPort
        fun url(path: String = "/"): String = proxy.url(path)
    }

    val list = mutableStateListOf<Tunnel>()

    /** 取或建一条映射；建好先试握（15 秒），失败抛 ApiError（preview-*）。 */
    suspend fun open(api: DshApi, label: String, port: Int, host: String = "localhost", scheme: String = "http", webapp: Boolean = false, samePort: Boolean = false): Tunnel = withContext(Dispatchers.IO) {
        val inst = api.client.session.instanceId
        val key = "$inst|$scheme://$host:$port|$webapp"
        synchronized(list) { list.firstOrNull { it.key == key } }?.let { return@withContext it }
        val p = api.previewProxy(port, host, scheme, webapp, preferredLocalPort = if (samePort || webapp) port else 0)
        p.probe()?.let { p.close(); throw it }
        val t = Tunnel(key, label, p, inst)
        withContext(Dispatchers.Main) { list.add(t) }
        t
    }

    fun close(t: Tunnel) { list.remove(t); Thread { try { t.proxy.close() } catch (_: Exception) {} }.start() }

    /** 换宿主 / 解绑后清掉别的宿主的映射。 */
    fun keepOnly(instanceId: String?) { list.filter { it.instanceId != instanceId }.forEach { close(it) } }

    fun closeAll() { list.toList().forEach { close(it) } }

    fun isPortBusy(e: Throwable): Boolean = (e as? ApiError)?.code == "preview-local-port-busy" ||
        e is java.net.BindException || e.cause is java.net.BindException
}
