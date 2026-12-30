package android.app

import android.os.LocaleList

open class Activity : android.content.Context() {
    val window: Any? get() = null
}

class LocaleManager { var applicationLocales: LocaleList = LocaleList.getEmptyLocaleList() }
