# ---- sing-box / libbox (gomobile generated bindings) ----
# gomobile generates Java wrappers that are called from native Go code by
# reflection/JNI name lookup. They must never be renamed or removed.
-keep class io.nekohasekai.libbox.** { *; }
-keep interface io.nekohasekai.libbox.** { *; }
-keep class go.** { *; }
-keep class go.Seq { *; }
-dontwarn go.**
-dontwarn io.nekohasekai.libbox.**

# Kotlin metadata / serialization
-keepattributes *Annotation*, InnerClasses, Signature, RuntimeVisibleAnnotations
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keep,includedescriptorclasses class ir.subrunner.**$$serializer { *; }
-keepclassmembers class ir.subrunner.** { *** Companion; }
-keepclasseswithmembers class ir.subrunner.** { kotlinx.serialization.KSerializer serializer(...); }

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# SnakeYAML (Clash import)
-keep class org.yaml.snakeyaml.** { *; }
-dontwarn org.yaml.snakeyaml.**

# Room
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# Keep enums used by reflection-free serialization stable
-keepclassmembers enum ir.subrunner.** { *; }
