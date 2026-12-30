package com.qdmz.dsh.data

import android.content.Context
import com.qdmz.dsh.core.DshJson
import com.qdmz.dsh.desktop.DeskPaths
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/**
 * 收藏离线内容库（桌面版）：JSON 文件存储（数据目录 favorites.json），全文搜索为不区分大小写的多词子串匹配。
 * 与安卓的 SQLite/FTS 版同一套接口与同一份导出格式，可以互相导入。
 */
@Serializable
data class Favorite(
    val id: Long = 0,
    val title: String,
    val body: String = "",
    val kind: String = "text",
    val ref: String = "",
    val tags: String = "",
    val note: String = "",
    val sessionId: String = "",
    val hostName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

class FavoritesStore private constructor(private val file: File) {
    private val ser = ListSerializer(Favorite.serializer())
    private var items: MutableList<Favorite> = load()

    private fun load(): MutableList<Favorite> = try {
        if (file.exists()) DshJson.decodeFromString(ser, file.readText()).toMutableList() else mutableListOf()
    } catch (_: Exception) { mutableListOf() }

    private fun save() {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(DshJson.encodeToString(ser, items))
        DeskPaths.restrict(tmp, false)
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    @Synchronized fun add(f: Favorite): Long {
        val id = (items.maxOfOrNull { it.id } ?: 0L) + 1
        items.add(f.copy(id = id)); save(); return id
    }

    @Synchronized fun update(f: Favorite) {
        val i = items.indexOfFirst { it.id == f.id }
        if (i >= 0) { items[i] = f; save() }
    }

    @Synchronized fun delete(id: Long) { if (items.removeAll { it.id == id }) save() }

    @Synchronized fun search(query: String, tag: String? = null): List<Favorite> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        val all = items.sortedByDescending { it.createdAt }.filter { f ->
            if (words.isEmpty()) true else {
                val hay = (f.title + "\n" + f.body + "\n" + f.tags + "\n" + f.note).lowercase()
                words.all { hay.contains(it) }
            }
        }
        return if (tag.isNullOrBlank()) all else all.filter { f -> f.tags.split(',').map { it.trim() }.contains(tag) }
    }

    @Synchronized fun allTags(): List<String> = items.flatMap { it.tags.split(',') }
        .map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()

    fun exportJson(): String = DshJson.encodeToString(ser, search(""))

    @Synchronized fun importJson(text: String): Int {
        val list = DshJson.decodeFromString(ser, text)
        val existing = items.map { it.title to it.createdAt }.toSet()
        var added = 0
        list.forEach { f -> if ((f.title to f.createdAt) !in existing) { add(f.copy(id = 0)); added++ } }
        return added
    }

    companion object {
        @Volatile private var inst: FavoritesStore? = null
        fun get(context: Context): FavoritesStore = inst ?: synchronized(this) {
            inst ?: FavoritesStore(File(DeskPaths.home, "favorites.json")).also { inst = it }
        }
    }
}
