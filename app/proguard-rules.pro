# Keep Kotlinx Serialization generated classes
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.booxsync.**$$serializer { *; }
-keepclassmembers class com.booxsync.** {
    *** Companion;
}
-keepclasseswithmembers class com.booxsync.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep WorkManager worker constructor
-keep class com.booxsync.sync.SyncWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# OkHttp optional platform classes
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
