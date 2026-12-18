# Keep Chaquopy Python->Kotlin event callback and bridge symbols in release builds
-keep class com.chaquo.python.** { *; }
-dontwarn com.chaquo.python.**

-keep interface com.chatsoul.her.bridge.PyEventCallback { *; }
-keep class * implements com.chatsoul.her.bridge.PyEventCallback { *; }
-keepclassmembers class com.chatsoul.her.bridge.** {
    *;
}
