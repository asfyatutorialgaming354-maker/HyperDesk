# HyperDesk OS — keep WebView bridge
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
