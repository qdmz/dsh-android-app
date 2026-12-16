# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.qdmz.dsh.**$$serializer { *; }
-keepclassmembers class com.qdmz.dsh.** { *** Companion; }
-keepclasseswithmembers class com.qdmz.dsh.** { kotlinx.serialization.KSerializer serializer(...); }
# OkHttp
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
# Tink (security-crypto)
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
# ZXing
-keep class com.journeyapps.barcodescanner.** { *; }
# 协议核心（core 模块）整体保留：体积很小，省掉 R8 全量模式下对 JSON/加密路径的任何激进优化风险；
# 同时保留行号，真机崩溃栈可读（v1.0.1）
-keep class com.qdmz.dsh.core.** { *; }
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
# kotlinx.serialization：@Serializable 类的 Companion / serializer() 不被裁剪
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}

# WebView JS 桥（服务器浏览器查看页、终端页）：@JavascriptInterface 方法不能被裁剪或改名
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
