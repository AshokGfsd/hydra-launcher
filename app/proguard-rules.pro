# Methods called from JavaScript must keep their names.
-keepclassmembers class com.aura.launcher.NativeBridge {
    @android.webkit.JavascriptInterface <methods>;
}
