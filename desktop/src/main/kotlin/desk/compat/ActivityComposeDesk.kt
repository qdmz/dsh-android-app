package androidx.activity.compose

import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/** 桌面「返回」：Esc 键 / 鼠标后退键 / 标题栏返回按钮，交给最后登记且启用的处理器。 */
object DeskBack {
    class Entry(var enabled: Boolean, var onBack: () -> Unit)
    val entries = mutableStateListOf<Entry>()
    fun dispatch(): Boolean {
        val e = entries.lastOrNull { it.enabled } ?: return false
        e.onBack(); return true
    }
}

@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val cur = rememberUpdatedState(onBack)
    val entry = remember { DeskBack.Entry(enabled) { cur.value() } }
    SideEffect { entry.enabled = enabled }
    DisposableEffect(entry) {
        DeskBack.entries.add(entry)
        onDispose { DeskBack.entries.remove(entry) }
    }
}

class ManagedActivityResultLauncher<I, O>(private val contract: ActivityResultContract<I, O>, private val cb: () -> (O) -> Unit) : ActivityResultLauncher<I>() {
    override fun launch(input: I) { contract.launchDesktop(input) { o -> cb()(o) } }
}

@Composable
fun <I, O> rememberLauncherForActivityResult(contract: ActivityResultContract<I, O>, onResult: (O) -> Unit): ManagedActivityResultLauncher<I, O> {
    val cur = rememberUpdatedState(onResult)
    return remember(contract.javaClass) { ManagedActivityResultLauncher(contract) { cur.value } }
}
