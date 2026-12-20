package com.qdmz.dsh.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.qdmz.dsh.core.DshJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * 收藏离线内容库：本地 SQLite + FTS4 全文索引（工程未引入 Room/KSP，用系统 SQLite 实现同等能力：
 * 收藏/标签/备注/全文搜索/导出导入，全部离线可用，不依赖宿主）。
 */
@Serializable
data class Favorite(
    val id: Long = 0,
    val title: String,
    val body: String = "",
    val kind: String = "text",          // text | file | link
    val ref: String = "",               // 文件路径或链接
    val tags: String = "",              // 逗号分隔
    val note: String = "",
    val sessionId: String = "",
    val hostName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

class FavoritesStore(context: Context) : SQLiteOpenHelper(context.applicationContext, "dsh_favorites.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE favorites(
            id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, body TEXT NOT NULL DEFAULT '',
            kind TEXT NOT NULL DEFAULT 'text', ref TEXT NOT NULL DEFAULT '', tags TEXT NOT NULL DEFAULT '',
            note TEXT NOT NULL DEFAULT '', session_id TEXT NOT NULL DEFAULT '', host_name TEXT NOT NULL DEFAULT '',
            created_at INTEGER NOT NULL)""")
        db.execSQL("CREATE VIRTUAL TABLE favorites_fts USING fts4(title, body, tags, note, content='favorites')")
        db.execSQL("""CREATE TRIGGER fav_ai AFTER INSERT ON favorites BEGIN
            INSERT INTO favorites_fts(rowid,title,body,tags,note) VALUES(new.id,new.title,new.body,new.tags,new.note); END""")
        db.execSQL("""CREATE TRIGGER fav_ad AFTER DELETE ON favorites BEGIN
            INSERT INTO favorites_fts(favorites_fts,rowid,title,body,tags,note) VALUES('delete',old.id,old.title,old.body,old.tags,old.note); END""")
        db.execSQL("""CREATE TRIGGER fav_au AFTER UPDATE ON favorites BEGIN
            INSERT INTO favorites_fts(favorites_fts,rowid,title,body,tags,note) VALUES('delete',old.id,old.title,old.body,old.tags,old.note);
            INSERT INTO favorites_fts(rowid,title,body,tags,note) VALUES(new.id,new.title,new.body,new.tags,new.note); END""")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {}

    private fun values(f: Favorite) = ContentValues().apply {
        put("title", f.title); put("body", f.body); put("kind", f.kind); put("ref", f.ref)
        put("tags", f.tags); put("note", f.note); put("session_id", f.sessionId)
        put("host_name", f.hostName); put("created_at", f.createdAt)
    }

    @Synchronized fun add(f: Favorite): Long = writableDatabase.insert("favorites", null, values(f))

    @Synchronized fun update(f: Favorite) {
        writableDatabase.update("favorites", values(f), "id=?", arrayOf(f.id.toString()))
    }

    @Synchronized fun delete(id: Long) {
        writableDatabase.delete("favorites", "id=?", arrayOf(id.toString()))
    }

    /** 全文搜索（FTS4 MATCH，词间 AND）；空查询返回全部。中文按子串兜底 LIKE 合并。 */
    @Synchronized fun search(query: String, tag: String? = null): List<Favorite> {
        val db = readableDatabase
        val rows = LinkedHashMap<Long, Favorite>()
        fun collect(sql: String, args: Array<String>) {
            db.rawQuery(sql, args).use { c ->
                while (c.moveToNext()) {
                    val f = Favorite(
                        id = c.getLong(0), title = c.getString(1), body = c.getString(2), kind = c.getString(3),
                        ref = c.getString(4), tags = c.getString(5), note = c.getString(6),
                        sessionId = c.getString(7), hostName = c.getString(8), createdAt = c.getLong(9))
                    rows.putIfAbsent(f.id, f)
                }
            }
        }
        val cols = "f.id,f.title,f.body,f.kind,f.ref,f.tags,f.note,f.session_id,f.host_name,f.created_at"
        val q = query.trim()
        if (q.isEmpty()) {
            collect("SELECT $cols FROM favorites f ORDER BY f.created_at DESC", emptyArray())
        } else {
            val match = q.split(Regex("\\s+")).filter { it.isNotBlank() }
                .joinToString(" ") { "\"" + it.replace("\"", "") + "\"*" }
            try {
                collect("SELECT $cols FROM favorites f JOIN favorites_fts ON favorites_fts.rowid=f.id WHERE favorites_fts MATCH ? ORDER BY f.created_at DESC", arrayOf(match))
            } catch (_: Exception) { /* FTS 语法异常时走 LIKE */ }
            val like = "%$q%"
            collect("SELECT $cols FROM favorites f WHERE f.title LIKE ? OR f.body LIKE ? OR f.tags LIKE ? OR f.note LIKE ? ORDER BY f.created_at DESC",
                arrayOf(like, like, like, like))
        }
        val all = rows.values.toList()
        return if (tag.isNullOrBlank()) all else all.filter { f -> f.tags.split(',').map { it.trim() }.contains(tag) }
    }

    @Synchronized fun allTags(): List<String> = search("").flatMap { it.tags.split(',') }
        .map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()

    /** 整库导出 JSON（换机备份）。 */
    fun exportJson(): String = DshJson.encodeToString(ListSerializer(Favorite.serializer()), search(""))

    /** 导入备份：按 title+createdAt 去重，返回新增条数。 */
    @Synchronized fun importJson(text: String): Int {
        val list = DshJson.decodeFromString(ListSerializer(Favorite.serializer()), text)
        val existing = search("").map { it.title to it.createdAt }.toSet()
        var added = 0
        list.forEach { f -> if ((f.title to f.createdAt) !in existing) { add(f.copy(id = 0)); added++ } }
        return added
    }

    companion object {
        @Volatile private var inst: FavoritesStore? = null
        fun get(context: Context): FavoritesStore = inst ?: synchronized(this) {
            inst ?: FavoritesStore(context).also { inst = it }
        }
    }
}
