# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class ** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.hunter.steady.**$$serializer { *; }
-keepclassmembers class com.hunter.steady.** { *** Companion; }
# Room entities are referenced by generated code; keep names stable for schema export.
-keep class com.hunter.steady.data.db.** { *; }
