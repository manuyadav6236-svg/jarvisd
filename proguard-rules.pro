# Keep kotlinx.serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.jarvis.assistant.ai.**$$serializer { *; }
-keepclassmembers class com.jarvis.assistant.ai.** {
    *** Companion;
}
-keep,includedescriptorclasses class com.jarvis.assistant.tools.**$$serializer { *; }
-keepclassmembers class com.jarvis.assistant.tools.** {
    *** Companion;
}
