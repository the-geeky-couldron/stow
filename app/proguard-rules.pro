# Stow ProGuard / R8 rules
-keep class dev.stow.backup.data.model.** { *; }
-keep class com.hierynomus.** { *; }
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.hierynomus.**
-dontwarn org.bouncycastle.**
