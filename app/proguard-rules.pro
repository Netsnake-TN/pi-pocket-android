# WebView calls these methods by name from JavaScript (window.PiNative.*). R8 must not
# rename or strip them, or the app bridge silently stops working.
-keepattributes *Annotation*
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class dev.pocketpi.ui.PocketBridge { *; }

# JNI resolves native methods by symbol name from libnlengine.so / libnativeloader.so.
-keepclasseswithmembernames class * {
    native <methods>;
}
-keep class com.nlengine.** { *; }

# Referenced by manifest / RemoteViews rather than from Kotlin code.
-keep class dev.pocketpi.NotifyReceiver { *; }
-keep class dev.pocketpi.GuestService { *; }
-keep class dev.pocketpi.MainActivity { *; }
-keep class dev.pocketpi.WebActivity { *; }
