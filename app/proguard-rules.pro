# WireGuard's Go backend calls back into these classes from native code.
-keep class com.wireguard.android.backend.** { *; }
-keep class com.wireguard.crypto.** { *; }
-keep class com.wireguard.config.** { *; }
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
