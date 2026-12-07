# Keep Kotlinx Serialization generated classes
-keepattributes *Annotation*, InnerClasses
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
