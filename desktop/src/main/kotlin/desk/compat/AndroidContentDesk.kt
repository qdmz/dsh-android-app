// 桌面兼容层：只实现 app/ 共享源码用到的那一小部分 android.content API，语义按桌面重新解释。
package android.content

import android.net.Uri
import com.qdmz.dsh.desktop.DeskPaths
import com.qdmz.dsh.desktop.DeskPrefs
import com.qdmz.dsh.desktop.DeskShell
import java.io.File
import java.io.InputStream
import java.io.OutputStream

interface SharedPreferences {
    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putStringSet(key: String, values: Set<String>?): Editor
        fun putInt(key: String, value: Int): Editor
        fun putLong(key: String, value: Long): Editor
        fun putFloat(key: String, value: Float): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun remove(key: String): Editor
        fun clear(): Editor
        fun commit(): Boolean
        fun apply()
    }
    fun interface OnSharedPreferenceChangeListener { fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) }
    fun getAll(): Map<String, *>
    fun getString(key: String, defValue: String?): String?
    fun getStringSet(key: String, defValues: Set<String>?): Set<String>?
    fun getInt(key: String, defValue: Int): Int
    fun getLong(key: String, defValue: Long): Long
    fun getFloat(key: String, defValue: Float): Float
    fun getBoolean(key: String, defValue: Boolean): Boolean
    fun contains(key: String): Boolean
    fun edit(): Editor
    fun registerOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener)
    fun unregisterOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener)
}

open class Context {
    companion object {
        const val MODE_PRIVATE = 0
        const val CLIPBOARD_SERVICE = "clipboard"
        const val CONNECTIVITY_SERVICE = "connectivity"
        const val NOTIFICATION_SERVICE = "notification"
        const val KEYGUARD_SERVICE = "keyguard"
        private val prefsCache = HashMap<String, SharedPreferences>()
        internal fun prefsFor(name: String, encrypted: Boolean): SharedPreferences = synchronized(prefsCache) {
            prefsCache.getOrPut(name + if (encrypted) "#enc" else "") {
                DeskPrefs(File(DeskPaths.sub("prefs"), name + if (encrypted) ".enc" else ".json"), encrypted)
            }
        }
        internal fun dropPrefs(name: String) = synchronized(prefsCache) {
            prefsCache.remove(name); prefsCache.remove("$name#enc")
            File(DeskPaths.sub("prefs"), "$name.json").delete(); File(DeskPaths.sub("prefs"), "$name.enc").delete()
        }
    }

    open val applicationContext: Context get() = this
    open val packageName: String get() = "com.qdmz.dsh.desktop"
    open val filesDir: File get() = DeskPaths.sub("files")
    open val cacheDir: File get() = DeskPaths.sub("cache")
    open fun getExternalFilesDir(type: String?): File? = if (type == null) DeskPaths.sub("external") else File(DeskPaths.sub("external"), type).also { it.mkdirs() }
    open fun getDatabasePath(name: String): File = File(DeskPaths.sub("databases"), name)
    open val contentResolver: ContentResolver get() = ContentResolver
    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefsFor(name, false)
    open fun deleteSharedPreferences(name: String): Boolean { dropPrefs(name); return true }
    open fun startActivity(intent: Intent) { DeskShell.handle(intent) }
    open fun getSystemService(name: String): Any? = when (name) {
        CLIPBOARD_SERVICE -> ClipboardManager
        else -> null
    }
    open fun <T> getSystemService(cls: Class<T>): T? = null
    open fun getString(id: Int): String = ""
}

/** 全局唯一上下文（桌面没有 Activity / Application 之分）。 */
object DesktopContext : Context()

object ContentResolver {
    fun openInputStream(uri: Uri): InputStream? = uri.toFile()?.takeIf { it.exists() }?.inputStream()
    fun openOutputStream(uri: Uri): OutputStream? = uri.toFile()?.let { it.parentFile?.mkdirs(); it.outputStream() }
    fun openOutputStream(uri: Uri, mode: String): OutputStream? = uri.toFile()?.let { it.parentFile?.mkdirs(); java.io.FileOutputStream(it, mode.contains("a")) }
    fun getType(uri: Uri): String? = uri.toFile()?.let { java.nio.file.Files.probeContentType(it.toPath()) }
    fun takePersistableUriPermission(uri: Uri, flags: Int) {}
}

class ClipData private constructor(val text: CharSequence?) {
    class Item(val text: CharSequence?) { fun coerceToText(ctx: Context): CharSequence = text ?: "" }
    val itemCount: Int get() = 1
    fun getItemAt(i: Int): Item = Item(text)
    companion object {
        fun newPlainText(label: CharSequence?, text: CharSequence?): ClipData = ClipData(text)
    }
}

object ClipboardManager {
    fun setPrimaryClip(clip: ClipData) { com.qdmz.dsh.desktop.DeskShell.copy(clip.text?.toString() ?: "") }
    val primaryClip: ClipData? get() = ClipData.newPlainText("", com.qdmz.dsh.desktop.DeskShell.paste())
    fun hasPrimaryClip(): Boolean = true
}

class Intent() {
    var action: String? = null
    var data: Uri? = null
    private var mType: String? = null
    val type: String? get() = mType
    fun setType(t: String?): Intent { mType = t; return this }
    var flags: Int = 0
    val extras = HashMap<String, Any?>()

    constructor(action: String?) : this() { this.action = action }
    constructor(action: String?, uri: Uri?) : this() { this.action = action; this.data = uri }
    constructor(other: Intent) : this() { action = other.action; data = other.data; mType = other.mType; extras.putAll(other.extras) }

    fun putExtra(k: String, v: String?): Intent { extras[k] = v; return this }
    fun putExtra(k: String, v: Boolean): Intent { extras[k] = v; return this }
    fun putExtra(k: String, v: Int): Intent { extras[k] = v; return this }
    fun putExtra(k: String, v: Uri?): Intent { extras[k] = v; return this }
    fun getStringExtra(k: String): String? = extras[k] as? String
    @Suppress("UNCHECKED_CAST") fun <T> getParcelableExtra(k: String): T? = extras[k] as T?
    @Suppress("UNCHECKED_CAST") fun getStringArrayListExtra(k: String): ArrayList<String>? = extras[k] as? ArrayList<String>
    val dataString: String? get() = data?.toString()
    fun addFlags(f: Int): Intent { flags = flags or f; return this }
    fun setDataAndType(u: Uri?, t: String?): Intent { data = u; mType = t; return this }
    fun setPackage(p: String?): Intent = this

    companion object {
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val ACTION_SEND = "android.intent.action.SEND"
        const val ACTION_SEND_MULTIPLE = "android.intent.action.SEND_MULTIPLE"
        const val ACTION_CHOOSER = "android.intent.action.CHOOSER"
        const val ACTION_PROCESS_TEXT = "android.intent.action.PROCESS_TEXT"
        const val EXTRA_TEXT = "android.intent.extra.TEXT"
        const val EXTRA_SUBJECT = "android.intent.extra.SUBJECT"
        const val EXTRA_STREAM = "android.intent.extra.STREAM"
        const val EXTRA_TITLE = "android.intent.extra.TITLE"
        const val EXTRA_INTENT = "android.intent.extra.INTENT"
        const val EXTRA_PROCESS_TEXT = "android.intent.extra.PROCESS_TEXT"
        const val FLAG_ACTIVITY_NEW_TASK = 0x10000000
        const val FLAG_ACTIVITY_CLEAR_TOP = 0x04000000
        const val FLAG_ACTIVITY_SINGLE_TOP = 0x20000000
        const val FLAG_GRANT_READ_URI_PERMISSION = 1
        const val FLAG_GRANT_WRITE_URI_PERMISSION = 2
        const val FLAG_UPDATE_CURRENT = 0x08000000
        const val FLAG_IMMUTABLE = 0x04000000
        fun createChooser(target: Intent, title: CharSequence?): Intent = Intent(ACTION_CHOOSER).also { it.extras[EXTRA_INTENT] = target }
    }
}
