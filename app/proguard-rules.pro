# R8 rules for the release build. Start narrow; add a rule only for a real break found when running the minified APK.
# SSH and terminal libraries load algorithms and classes by name.
-keep class org.connectbot.** { *; }
-dontwarn org.connectbot.**
# Ed25519 through Conscrypt, Argon2id through the Bouncy Castle lightweight API (used directly; the provider is not installed).
-keep class org.conscrypt.** { *; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Vosk (offline wake word, voice/auto/VoskWake.kt) reaches its native library through JNA, which finds classes, fields and native methods by their names: R8 must not rename or strip them
-keep class com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure { public *; }
-keepclassmembers class * extends com.sun.jna.Callback { public *; }
-dontwarn java.awt.**
