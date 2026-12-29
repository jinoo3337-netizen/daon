# Keep the JavaScript bridge methods reachable if minification is ever enabled.
-keepclassmembers class com.daonhaus.field.MainActivity$AndroidBridge {
    @android.webkit.JavascriptInterface <methods>;
}
