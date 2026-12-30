# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class ** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.hunter.steady.**$$serializer { *; }
-keepclassmembers class com.hunter.steady.** { *** Companion; }
# Room entities are referenced by generated code; keep names stable for schema export.
-keep class com.hunter.steady.data.db.** { *; }

# ML Kit barcode scanning: its components are discovered by reflection at startup (ComponentRegistrar classes listed
# in manifest meta-data). R8 full mode stripped them, so BarcodeScanning.getClient() threw a NullPointerException
# the moment the Scan tab opened — release builds only; debug was fine.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_barcode** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_common.** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-keep class com.google.firebase.components.** { *; }
