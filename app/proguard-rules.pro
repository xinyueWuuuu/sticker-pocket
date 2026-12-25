# Keep JavaScriptInterface methods for Android WebView bridge
-keepclassmembers class com.stickerpocket.app.MainActivity$AndroidBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
