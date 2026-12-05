package com.aura.launcher

import android.webkit.JavascriptInterface

/**
 * Everything the web UI can ask the phone to do. It is exposed to JavaScript as `window.AuraNative`.
 * The WebView only ever loads the bundled page (see MainActivity), so no outside site can reach it.
 * Every call is small and validated; anything touching the UI hops to the main thread.
 */
class NativeBridge(private val act: MainActivity, private val repo: AppRepository) {

    private val pkgRegex = Regex("^[A-Za-z0-9_.]{1,255}$")

    @JavascriptInterface
    fun getApps(): String = repo.json()

    @JavascriptInterface
    fun launch(pkg: String) {
        if (pkgRegex.matches(pkg)) act.runOnUiThread { act.launchPackage(pkg) }
    }

    @JavascriptInterface
    fun appInfo(pkg: String) {
        if (pkgRegex.matches(pkg)) act.runOnUiThread { act.openAppInfo(pkg) }
    }

    @JavascriptInterface
    fun uninstall(pkg: String) {
        if (pkgRegex.matches(pkg)) act.runOnUiThread { act.uninstallPackage(pkg) }
    }

    @JavascriptInterface
    fun battery(): String = act.batteryJson()

    @JavascriptInterface
    fun vibrate(ms: Int) = act.vibrate(ms)

    @JavascriptInterface
    fun saveFile(name: String, mime: String, text: String): String = act.saveText(name, mime, text)

    @JavascriptInterface
    fun hasSpeech(): Boolean = act.hasSpeech()

    @JavascriptInterface
    fun listen() {
        act.runOnUiThread { act.startSpeech() }
    }
}
