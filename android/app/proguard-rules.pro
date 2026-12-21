-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.lucio.guzzobot.data.remote.** { *; }

# NEXUS: lo sblocco via Shizuku chiama per riflessione il metodo privato newProcess.
-keep class rikka.shizuku.Shizuku { private static *** newProcess(...); }
