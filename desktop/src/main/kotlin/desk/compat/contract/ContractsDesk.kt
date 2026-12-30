package androidx.activity.result.contract

import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResult
import androidx.activity.result.PickVisualMediaRequest
import com.qdmz.dsh.desktop.DeskFiles

/** 桌面版「Activity 结果」：文件选择 / 保存对话框，权限请求一律视为同意。 */
abstract class ActivityResultContract<I, O> {
    abstract fun launchDesktop(input: I, callback: (O) -> Unit)
}

object ActivityResultContracts {
    class GetContent : ActivityResultContract<String, Uri?>() {
        override fun launchDesktop(input: String, callback: (Uri?) -> Unit) = DeskFiles.openOne(DeskFiles.filterFor(input)) { callback(it?.let(Uri::fromFile)) }
    }
    class GetMultipleContents : ActivityResultContract<String, List<Uri>>() {
        override fun launchDesktop(input: String, callback: (List<Uri>) -> Unit) = DeskFiles.openMany(DeskFiles.filterFor(input)) { callback(it.map(Uri::fromFile)) }
    }
    class OpenDocument : ActivityResultContract<Array<String>, Uri?>() {
        override fun launchDesktop(input: Array<String>, callback: (Uri?) -> Unit) = DeskFiles.openOne(DeskFiles.filterFor(*input)) { callback(it?.let(Uri::fromFile)) }
    }
    class OpenMultipleDocuments : ActivityResultContract<Array<String>, List<Uri>>() {
        override fun launchDesktop(input: Array<String>, callback: (List<Uri>) -> Unit) = DeskFiles.openMany(DeskFiles.filterFor(*input)) { callback(it.map(Uri::fromFile)) }
    }
    class OpenDocumentTree : ActivityResultContract<Uri?, Uri?>() {
        override fun launchDesktop(input: Uri?, callback: (Uri?) -> Unit) = DeskFiles.openDir { callback(it?.let(Uri::fromFile)) }
    }
    open class CreateDocument(private val mime: String = "*/*") : ActivityResultContract<String, Uri?>() {
        override fun launchDesktop(input: String, callback: (Uri?) -> Unit) = DeskFiles.save(input) { callback(it?.let(Uri::fromFile)) }
    }
    open class PickVisualMedia : ActivityResultContract<PickVisualMediaRequest, Uri?>() {
        sealed interface VisualMediaType
        object ImageOnly : VisualMediaType
        object VideoOnly : VisualMediaType
        object ImageAndVideo : VisualMediaType
        class SingleMimeType(val mimeType: String) : VisualMediaType
        override fun launchDesktop(input: PickVisualMediaRequest, callback: (Uri?) -> Unit) = DeskFiles.openOne(DeskFiles.mediaFilter(input.mediaType)) { callback(it?.let(Uri::fromFile)) }
    }
    class PickMultipleVisualMedia(private val max: Int = 10) : ActivityResultContract<PickVisualMediaRequest, List<Uri>>() {
        override fun launchDesktop(input: PickVisualMediaRequest, callback: (List<Uri>) -> Unit) = DeskFiles.openMany(DeskFiles.mediaFilter(input.mediaType)) { callback(it.take(max).map(Uri::fromFile)) }
    }
    class RequestPermission : ActivityResultContract<String, Boolean>() {
        override fun launchDesktop(input: String, callback: (Boolean) -> Unit) = callback(true)
    }
    class RequestMultiplePermissions : ActivityResultContract<Array<String>, Map<String, Boolean>>() {
        override fun launchDesktop(input: Array<String>, callback: (Map<String, Boolean>) -> Unit) = callback(input.associateWith { true })
    }
    class StartActivityForResult : ActivityResultContract<Intent, ActivityResult>() {
        override fun launchDesktop(input: Intent, callback: (ActivityResult) -> Unit) { com.qdmz.dsh.desktop.DeskShell.handle(input); callback(ActivityResult(0, null)) }
    }
}
