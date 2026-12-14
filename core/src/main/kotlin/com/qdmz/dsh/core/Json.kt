package com.qdmz.dsh.core

import kotlinx.serialization.json.*

/** 宽松 JSON 读取：宿主形状随版本变，逐字段挑，认不出就给缺省值，不让半截对象把 UI 弄崩。 */
val DshJson = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true; isLenient = true }

fun JsonElement?.obj(): JsonObject? = this as? JsonObject
fun JsonElement?.arr(): JsonArray? = this as? JsonArray
fun JsonElement?.prim(): JsonPrimitive? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }

fun JsonObject?.str(key: String): String = this?.get(key).prim()?.takeIf { it.isString }?.content ?: ""
fun JsonObject?.strOrNull(key: String): String? = this?.get(key).prim()?.takeIf { it.isString }?.content
fun JsonObject?.long(key: String, def: Long = 0): Long = this?.get(key).prim()?.longOrNull ?: this?.get(key).prim()?.doubleOrNull?.toLong() ?: def
fun JsonObject?.longOrNull(key: String): Long? = this?.get(key).prim()?.longOrNull ?: this?.get(key).prim()?.doubleOrNull?.toLong()
fun JsonObject?.int(key: String, def: Int = 0): Int = long(key, def.toLong()).toInt()
fun JsonObject?.double(key: String): Double? = this?.get(key).prim()?.doubleOrNull
fun JsonObject?.bool(key: String): Boolean = this?.get(key).prim()?.booleanOrNull == true
fun JsonObject?.boolOrNull(key: String): Boolean? = this?.get(key).prim()?.booleanOrNull
fun JsonObject?.o(key: String): JsonObject? = this?.get(key).obj()
fun JsonObject?.a(key: String): JsonArray = this?.get(key).arr() ?: JsonArray(emptyList())
fun JsonObject?.objs(key: String): List<JsonObject> = a(key).mapNotNull { it.obj() }
fun JsonObject?.strs(key: String): List<String> = a(key).mapNotNull { it.prim()?.takeIf { p -> p.isString }?.content }

/** 任意 JSON 值转显示文本。 */
fun JsonElement?.display(): String = when (this) {
    null, JsonNull -> ""
    is JsonPrimitive -> content
    else -> DshJson.encodeToString(JsonElement.serializer(), this)
}

/** title/description 可能是字符串或多语言表：优先中文。 */
fun localizedText(v: JsonElement?): String {
    if (v == null || v is JsonNull) return ""
    if (v is JsonPrimitive) return v.content
    val m = v.obj() ?: return ""
    for (k in listOf("zh-CN", "zh", "zh-Hans", "en", "en-US")) {
        val t = m.str(k)
        if (t.isNotEmpty()) return t
    }
    return m.values.firstNotNullOfOrNull { it.prim()?.content?.takeIf { s -> s.isNotEmpty() } } ?: ""
}

/** 构造 JSON 的小工具：jsonOf("a" to 1, "b" to "x")，null 值自动丢弃。 */
fun jsonOf(vararg pairs: Pair<String, Any?>): JsonObject = buildJsonObject {
    for ((k, v) in pairs) {
        val e = toJsonElement(v) ?: continue
        put(k, e)
    }
}

fun toJsonElement(v: Any?): JsonElement? = when (v) {
    null -> null
    is JsonElement -> v
    is String -> JsonPrimitive(v)
    is Number -> JsonPrimitive(v)
    is Boolean -> JsonPrimitive(v)
    is Map<*, *> -> buildJsonObject { v.forEach { (k, vv) -> toJsonElement(vv)?.let { put(k.toString(), it) } } }
    is Collection<*> -> JsonArray(v.mapNotNull { toJsonElement(it) })
    is Array<*> -> JsonArray(v.mapNotNull { toJsonElement(it) })
    else -> JsonPrimitive(v.toString())
}

fun parseJsonOrNull(text: String): JsonElement? = try { DshJson.parseToJsonElement(text) } catch (_: Exception) { null }
