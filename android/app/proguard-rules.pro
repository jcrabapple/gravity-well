# Gravity Well release (R8) rules.

-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.**
-keepclassmembers,allowobfuscation class **$$serializer {
    *;
}
-keep class us.snakepit.gravitywell.net.** { *; }
-keep interface us.snakepit.gravitywell.**.*Api { *; }
-keep @kotlinx.serialization.Serializable class us.snakepit.gravitywell.** { *; }
-keepclassmembers @kotlinx.serialization.Serializable class us.snakepit.gravitywell.** {
    *;
}
