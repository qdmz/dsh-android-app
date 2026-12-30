package androidx.compose.ui.graphics

/** 共享源码 import 的 android.graphics.Bitmap.asImageBitmap() 在桌面上的对应。 */
fun android.graphics.Bitmap.asImageBitmap(): ImageBitmap = this.image.toComposeImageBitmap()
