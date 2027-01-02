package com.qdmz.dsh.desktop

import com.qdmz.dsh.core.DshJson
import com.qdmz.dsh.core.jsonOf
import com.qdmz.dsh.core.o
import com.qdmz.dsh.core.obj
import com.qdmz.dsh.core.parseJsonOrNull
import com.qdmz.dsh.core.str
import com.qdmz.dsh.core.strOrNull
import com.qdmz.dsh.core.userText
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.SecureRandom

/**
 * 扩展页本机服务（桌面版扩展页宿主）：
 * - 每个扩展一个 HttpServer，只绑 127.0.0.1、随机端口——端口不同即源不同，扩展之间 localStorage / Cookie 互不相通；
 * - 只读扩展目录里的文件（规范化路径必须在目录内），HTML 响应里注入 bridge 脚本（含本次随机密钥）；
 * - bridge 消息 POST /__dsh/msg：校验 Host、Origin 与密钥，fetch 只许访问本扩展白名单里的 service，路径 / 方法校验与安卓一致；
 * - 不注入任何凭据，宿主请求经已配对的加密通道（extension/data）。
 */
object DeskExtServer {
    private class Inst(val server: HttpServer, val port: Int, val key: String)
    private val servers = HashMap<String, Inst>()
    private val rnd = SecureRandom()
    // 内嵌显示时扩展页发 close：回调关闭页面（系统浏览器里则由页面自己 window.close()）。
    val onClose = java.util.concurrent.ConcurrentHashMap<String, () -> Unit>()
    // 该扩展当前是否内嵌显示（注入给页面，页面可据此隐藏自己的「关闭」按钮等）。
    val embedded = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    @Synchronized
    fun open(slug: String, dir: File, theme: String, vars: Map<String, String>): String {
        servers[slug]?.let { return "http://127.0.0.1:${it.port}/index.html" }
        val key = ByteArray(18).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 16)
        val port = server.address.port
        val services = (dir.resolve(".dsh-services.txt").takeIf { it.exists() }?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()).toSet() + slug
        val root = dir.canonicalFile
        server.createContext("/") { ex ->
            try {
                if (!hostOk(ex, port)) { send(ex, 403, "text/plain", "forbidden".toByteArray()); return@createContext }
                val path = ex.requestURI.path ?: "/"
                if (path == "/__dsh/msg") { handleMsg(ex, slug, key, port, services); return@createContext }
                if (ex.requestMethod != "GET" && ex.requestMethod != "HEAD") { send(ex, 405, "text/plain", ByteArray(0)); return@createContext }
                val rel = java.net.URLDecoder.decode(path.trimStart('/').ifEmpty { "index.html" }, "UTF-8")
                val f = File(root, rel).canonicalFile
                if (!f.path.startsWith(root.path + File.separator) || !f.isFile || f.name == ".dsh-services.txt") { send(ex, 404, "text/plain", "not found".toByteArray()); return@createContext }
                var bytes = f.readBytes()
                val mime = mimeOf(f.name)
                if (mime.startsWith("text/html")) bytes = inject(bytes.decodeToString(), slug, key, theme, vars).toByteArray()
                send(ex, 200, mime, bytes)
            } catch (e: Exception) {
                try { send(ex, 500, "text/plain", (e.message ?: "error").toByteArray()) } catch (_: Exception) {}
            }
        }
        server.executor = java.util.concurrent.Executors.newFixedThreadPool(4) { r -> Thread(r, "dsh-ext-$slug").apply { isDaemon = true } }
        server.start()
        servers[slug] = Inst(server, port, key)
        return "http://127.0.0.1:$port/index.html"
    }

    @Synchronized fun stop(slug: String) { servers.remove(slug)?.server?.stop(0) }
    @Synchronized fun stopAll() { servers.values.forEach { it.server.stop(0) }; servers.clear() }

    /** 防 DNS 重绑定：只认 127.0.0.1:<端口> / localhost:<端口>。 */
    private fun hostOk(ex: HttpExchange, port: Int): Boolean {
        val h = ex.requestHeaders.getFirst("Host") ?: return false
        return h == "127.0.0.1:$port" || h == "localhost:$port"
    }

    private fun send(ex: HttpExchange, code: Int, mime: String, body: ByteArray) {
        ex.responseHeaders.add("Content-Type", mime)
        ex.responseHeaders.add("Cache-Control", "no-store")
        ex.responseHeaders.add("X-Content-Type-Options", "nosniff")
        ex.responseHeaders.add("Referrer-Policy", "no-referrer")
        ex.sendResponseHeaders(code, if (ex.requestMethod == "HEAD" || body.isEmpty()) -1 else body.size.toLong())
        if (ex.requestMethod != "HEAD" && body.isNotEmpty()) ex.responseBody.use { it.write(body) } else ex.close()
    }

    private fun mimeOf(n: String): String = when (n.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "text/html; charset=utf-8"; "js", "mjs" -> "text/javascript; charset=utf-8"; "css" -> "text/css; charset=utf-8"
        "json" -> "application/json; charset=utf-8"; "svg" -> "image/svg+xml"; "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"; "webp" -> "image/webp"; "ico" -> "image/x-icon"; "woff" -> "font/woff"; "woff2" -> "font/woff2"
        "txt", "md" -> "text/plain; charset=utf-8"; "wasm" -> "application/wasm"; else -> "application/octet-stream"
    }

    private fun jsStr(s: String) = DshJson.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive(s))

    private fun inject(html: String, slug: String, key: String, theme: String, vars: Map<String, String>): String {
        val setVars = vars.entries.joinToString("") { "s.setProperty(${jsStr(it.key)},${jsStr(it.value)});" }
        val script = """<script>(function(){
window.__DSH_EXTENSION__={protocolVersion:'1',slug:${jsStr(slug)},theme:{mode:${jsStr(theme)}},host:'desktop',embedded:${embedded[slug] == true}};
var K=${jsStr(key)};
function apply(){document.documentElement.setAttribute('data-dsh-theme',${jsStr(theme)});var s=document.documentElement.style;$setVars}
apply();document.addEventListener('DOMContentLoaded',apply);
window.ReactNativeWebView={postMessage:function(raw){
 var kind='';try{kind=JSON.parse(raw).kind||''}catch(e){}
 fetch('/__dsh/msg',{method:'POST',headers:{'X-Dsh-Key':K,'Content-Type':'application/json'},body:raw})
  .then(function(r){return r.json()}).then(function(reply){
   if(reply&&reply.id!==undefined)window.dispatchEvent(new CustomEvent('dsh-extension-reply',{detail:reply}));
   if(kind==='close'){try{window.close()}catch(e){}}
  }).catch(function(){});
}};
})();</script>"""
        val i = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(html)
        return if (i != null) html.substring(0, i.range.last + 1) + script + html.substring(i.range.last + 1) else script + html
    }

    private fun handleMsg(ex: HttpExchange, slug: String, key: String, port: Int, services: Set<String>) {
        val origin = ex.requestHeaders.getFirst("Origin")
        if (ex.requestMethod != "POST" || ex.requestHeaders.getFirst("X-Dsh-Key") != key ||
            (origin != null && origin != "http://127.0.0.1:$port" && origin != "http://localhost:$port")) {
            send(ex, 403, "application/json", "{}".toByteArray()); return
        }
        val raw = ex.requestBody.use { it.readBytes() }.decodeToString()
        val msg = parseJsonOrNull(raw)?.obj() ?: run { send(ex, 400, "application/json", "{}".toByteArray()); return }
        val id = msg.str("id")
        val reply: JsonObject? = when (msg.str("kind")) {
            "error" -> { DeskShell.toast(msg.str("message")); null }
            "card" -> { DeskShell.toast(msg.str("title")); null }
            "toast" -> { DeskShell.toast(msg.str("message").ifBlank { msg.str("text") }); null }
            "close" -> { onClose[slug]?.let { cb -> javax.swing.SwingUtilities.invokeLater(cb) }; null }
            "fetch" -> runBlocking {
                try {
                    val service = msg.str("service")
                    if (service !in services) throw IllegalStateException(L.t("扩展只能访问自己的服务（$service 不在本扩展白名单内）", "Extensions may only access their own service ($service is not in this extension's allowlist)"))
                    val path = msg.str("path")
                    if (path.contains("://") || path.startsWith("//") || path.contains('\\') || path.split('/').any { it == ".." })
                        throw IllegalStateException(L.t("扩展请求路径不合规", "Extension request path not allowed"))
                    val method = msg.str("method").ifBlank { "GET" }.uppercase()
                    if (method !in setOf("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD"))
                        throw IllegalStateException(L.t("扩展请求方法不合规", "Extension request method not allowed"))
                    val api = AppState.api ?: throw IllegalStateException("not connected")
                    val res = api.extensionData(service, path, method, msg.strOrNull("body"), msg.strOrNull("contentType"))
                    jsonOf("id" to id, "ok" to true, "payload" to res)
                } catch (e: Exception) {
                    jsonOf("id" to id, "ok" to false, "payload" to jsonOf("error" to e.userText()))
                }
            }
            "action" -> if (msg.str("action") == "chat.draft") {
                val text = msg.o("params")?.str("text")?.take(8000).orEmpty()
                javax.swing.SwingUtilities.invokeLater {
                    AppState.pendingShare.value = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
                    Nav.root(Route.Sessions)
                    DeskTray.bringToFront.value++
                }
                jsonOf("id" to id, "ok" to true, "payload" to jsonOf("result" to jsonOf("opened" to "new-chat")))
            } else jsonOf("id" to id, "ok" to false, "payload" to jsonOf("code" to "extension-action-unknown", "error" to L.t("这个动作 App 未开放", "This action is not available in the app")))
            else -> null
        }
        send(ex, 200, "application/json; charset=utf-8", (reply?.let { DshJson.encodeToString(JsonObject.serializer(), it) } ?: "{}").toByteArray())
    }
}
