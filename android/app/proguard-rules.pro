# Keep kotlinx.serialization serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keep,includedescriptorclasses class com.roastspend.app.**$$serializer { *; }
-keepclassmembers class com.roastspend.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.roastspend.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
