# Pengerasan closed-source (pemilik 2026-12-30): APK
# dibongkar tidak boleh terbaca polos. R8 full mode +
# obfuscation + strip log produksi.
-repackageclasses ''
-allowaccessmodification
-overloadaggressively
-renamesourcefileattribute SourceFile
-keepattributes !SourceFile,!LineNumberTable,!LocalVariableTable,!LocalVariableTypeTable
-obfuscationdictionary obfuscation-dictionary.txt
-classobfuscationdictionary obfuscation-dictionary.txt
-packageobfuscationdictionary obfuscation-dictionary.txt

# Log produksi dibuang.
-assumenosideeffects class android.util.Log {
    public static *** v(...);
    public static *** d(...);
    public static *** i(...);
    public static *** w(...);
    public static *** e(...);
    public static *** wtf(...);
}

# Entry point manifest + komponen Android.
-keep class id.tasirin.streaming.MainActivity { *; }
# GlideModule dibaca lewat meta-data manifest (refleksi).
-keep class id.tasirin.streaming.PosterGlideModule { *; }
-keep class * extends android.app.Activity { *; }
-keep class * extends android.app.Application { *; }
-keep class * extends android.content.BroadcastReceiver { *; }
-keep class * extends android.content.ContentProvider { *; }
-keep class * extends android.app.Service { *; }

# Media3/ExoPlayer, Glide, OkHttp: consumer rules bawaan
# library menangani sebagian; jaga refleksi/JNI yang dipakai.
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
-keep class com.bumptech.glide.** { *; }
-dontwarn com.bumptech.glide.**
-dontwarn okhttp3.**
-dontwarn okio.**
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
