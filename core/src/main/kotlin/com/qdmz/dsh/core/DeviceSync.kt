package com.qdmz.dsh.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 换机同步文本（type = dsh-device-sync，v1.1.6 抽到 core 便于单测，鸿蒙 1.1.1 同口径）。
 *
 * 只迁移偏好（外观/语言/布局/通知等）与宿主名称（只用于提示「需要重新配对哪台」）、收藏条数；
 * 不迁移配对与凭据——新手机仍需扫电脑上的配对码。
 *
 * 导出 v2：{ type, v: 2, prefs: {...}, hosts: [{name, instanceId}], favorites: n }。
 * 解析兼容：鸿蒙 1.1.0 带重复顶层字段（theme / notify '1'|'0' / hostName / instanceId / favoritesCount）、
 * 鸿蒙早期只有扁平字段、安卓 v1（prefs 嵌套）。
 */
object DeviceSync {
    const val TYPE = "dsh-device-sync"
    const val VERSION = 2

    /** 文本是不是换机同步码（配对页扫到它时转去换机同步，而不是报「不是配对二维码」）。 */
    fun isSyncText(raw: String?): Boolean {
        val t = raw?.trim() ?: return false
        if (!t.startsWith("{")) return false
        return parseJsonOrNull(t)?.obj().str("type") == TYPE
    }

    /**
     * 把新旧格式归一成 prefs 对象：prefs 里没有的 theme / notify / lang 从顶层旧字段补，
     * notify 的 "1"/"0" 转布尔，旧主题值 dynamic → system。
     */
    fun prefsOf(root: JsonObject?): JsonObject {
        val p = root.o("prefs")?.toMutableMap() ?: mutableMapOf()
        if (p["theme"] == null) root.strOrNull("theme")?.let { p["theme"] = JsonPrimitive(it) }
        if (p["lang"] == null) root.strOrNull("lang")?.let { p["lang"] = JsonPrimitive(it) }
        if (p["notify"] == null) {
            root.boolOrNull("notify")?.let { p["notify"] = JsonPrimitive(it) }
                ?: root.strOrNull("notify")?.let { if (it == "1" || it == "0") p["notify"] = JsonPrimitive(it == "1") }
        }
        (p["theme"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { t ->
            when (t) {
                "dynamic" -> { p["theme"] = JsonPrimitive("system"); if (p["dynamicColor"] == null) p["dynamicColor"] = JsonPrimitive(true) }
                "system", "light", "dark" -> {}
                else -> p.remove("theme")
            }
        }
        return JsonObject(p)
    }

    /** 宿主显示名（没有名字用实例号前 12 位）；兼容旧扁平 hostName / instanceId。 */
    fun hostLabels(root: JsonObject?): List<String> {
        val rows = root.objs("hosts").map { it.str("name").ifBlank { it.str("instanceId").take(12) } }.filter { it.isNotBlank() }
        if (rows.isNotEmpty()) return rows
        return listOf(root.str("hostName").ifBlank { root.str("instanceId").take(12) }).filter { it.isNotBlank() }
    }

    fun favoritesOf(root: JsonObject?): Int = root.longOrNull("favorites")?.toInt() ?: root.longOrNull("favoritesCount")?.toInt() ?: 0
}
