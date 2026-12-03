package com.hydra.launcher

import android.app.Activity
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var web: WebView
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("hydra", MODE_PRIVATE) }
    private val launcher by lazy { getSystemService(LauncherApps::class.java) }
    private var ready = false
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val assetUrl = "file:///android_asset/index.html"
    private val voiceRequest = 12
    private var rootView: FrameLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Use the real system bars and inset the local UI on edge-to-edge Android versions.
        window.statusBarColor = Color.rgb(21,49,60)
        window.navigationBarColor = Color.rgb(10,16,24)
        web = WebView(this).apply {
            setBackgroundColor(Color.rgb(10,16,24))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            settings.blockNetworkLoads = true
            addJavascriptInterface(Bridge(), "HydraNative")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.toString() != assetUrl
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    if (request.url.toString() == assetUrl) null else WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                override fun onPageFinished(view: WebView, url: String) { if (url == assetUrl) { ready = true; js("window.hydraRefreshHome?.()") } }
            }
        }
        val root = FrameLayout(this)
        rootView = root
        root.setBackgroundColor(Color.rgb(10,16,24))
        root.addView(web, FrameLayout.LayoutParams(-1,-1))
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout() or android.view.WindowInsets.Type.ime())
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom)
            } else v.setPadding(insets.systemWindowInsetLeft,insets.systemWindowInsetTop,insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
            insets
        }
        setContentView(root)
        if (Build.VERSION.SDK_INT < 35) { root.fitsSystemWindows = false; window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION }
        root.requestApplyInsets()
        web.loadUrl(assetUrl)
        tts = TextToSpeech(this) { status -> ttsReady = status == TextToSpeech.SUCCESS; if(ttsReady) tts?.language = Locale.getDefault() }
    }
    private fun js(script: String) { if (ready && !isDestroyed) web.evaluateJavascript(script, null) }
    private fun quote(s: String) = JSONObject.quote(s)
    private fun apps() = launcher.getActivityList(null, Process.myUserHandle()).filter { it.componentName.packageName != packageName }.sortedBy { it.label.toString().lowercase(Locale.ROOT) }
    private fun icon(info: android.content.pm.LauncherActivityInfo): String {
        val bitmap = Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888)
        return try { val d = info.getBadgedIcon(0); d.setBounds(0,0,64,64); d.draw(Canvas(bitmap)); val out = ByteArrayOutputStream(); bitmap.compress(Bitmap.CompressFormat.PNG,100,out); "data:image/png;base64," + Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP) } finally { bitmap.recycle() }
    }
    private fun listApps() {
        worker.execute {
            try { val result = JSONArray(); apps().forEach { a -> result.put(JSONObject().put("id",a.componentName.flattenToString()).put("name",a.label.toString()).put("icon",runCatching { icon(a) }.getOrDefault(""))) }; runOnUiThread { js("window.hydraApps(${result})") } }
            catch (e: Exception) { runOnUiThread { js("window.hydraAppsError(${quote("Unable to load apps")})") } }
        }
    }
    private fun launch(id: String): Boolean = try {
        val component = ComponentName.unflattenFromString(id) ?: error("Invalid component")
        val info = apps().firstOrNull { it.componentName == component } ?: error("App unavailable")
        launcher.startMainActivity(component,Process.myUserHandle(),null,null)
        val history = JSONArray(prefs.getString("recent","[]")); val next = JSONArray().put(JSONObject().put("id",id).put("name",info.label.toString()).put("time",System.currentTimeMillis()))
        for(i in 0 until minOf(history.length(),19)) { next.put(history.getJSONObject(i)) }
        prefs.edit().putString("recent",next.toString()).apply(); true
    } catch(e: Exception) { false }
    private fun result(id: Int, title: String, message: String, speak: Boolean) {
        js("window.hydraResult($id,${quote(title)},${quote(message)})")
        if (speak && ttsReady) tts?.speak(message,TextToSpeech.QUEUE_FLUSH,null,"hydra-$id")
    }
    private fun chooseHome() {
        try {
            if (Build.VERSION.SDK_INT >= 29) { val roles=getSystemService(RoleManager::class.java); if(roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) { startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME),13); return } }
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        } catch(e: Exception) { js("window.hydraNotice('Open Settings > Default apps > Home app')") }
    }
    inner class Bridge {
        @JavascriptInterface fun loadApps() = runOnUiThread { listApps() }
        @JavascriptInterface fun launchApp(id:String) = runOnUiThread { if(!launch(id)) js("window.hydraNotice('App could not be opened')") }
        @JavascriptInterface fun recent(): String = prefs.getString("recent","[]") ?: "[]"
        @JavascriptInterface fun uninstallApp(id:String) = runOnUiThread {
            try {
                val component=ComponentName.unflattenFromString(id) ?: error("Invalid app")
                if(component.packageName == packageName || apps().none { it.componentName == component }) error("App unavailable")
                startActivity(Intent(Intent.ACTION_DELETE, android.net.Uri.fromParts("package", component.packageName, null)))
            } catch(e: Exception) { js("window.hydraNotice('Uninstall unavailable for this app')") }
        }
        @JavascriptInterface fun clearRecent() = runOnUiThread { prefs.edit().remove("recent").apply(); js("window.hydraRecentCleared?.()") }
        @JavascriptInterface fun appInfo(id:String) = runOnUiThread {
            try {
                val component=ComponentName.unflattenFromString(id) ?: error("Invalid component")
                if(apps().none { it.componentName == component }) error("App unavailable")
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package",component.packageName,null)))
            } catch(e:Exception) { js("window.hydraNotice('App info unavailable')") }
        }
        @JavascriptInterface fun setTheme(key:String) = runOnUiThread {
            val colors=when(key) {
                "neural" -> intArrayOf(Color.rgb(21,49,60),Color.rgb(10,16,24))
                "blue" -> intArrayOf(Color.rgb(37,53,73),Color.rgb(9,12,16))
                "red" -> intArrayOf(Color.rgb(56,26,37),Color.rgb(16,9,13))
                else -> return@runOnUiThread
            }
            window.statusBarColor=colors[0]; window.navigationBarColor=colors[1]
            rootView?.setBackgroundColor(colors[1])
        }
        @JavascriptInterface fun openSystemAssistant() = runOnUiThread {
            try {
                // Use only a public activity intent; never call hidden system launchAssist APIs.
                val selected = Settings.Secure.getString(contentResolver, "assistant")
                val component = selected?.let { ComponentName.unflattenFromString(it) }
                val intent = Intent(Intent.ACTION_ASSIST)
                if (component == null || component.packageName == packageName) {
                    js("window.hydraSystemAssistantUnavailable?.()")
                    return@runOnUiThread
                }
                intent.setPackage(component.packageName)
                val resolved = intent.resolveActivity(packageManager)
                if (resolved == null || resolved.packageName != component.packageName) {
                    js("window.hydraSystemAssistantUnavailable?.()")
                    return@runOnUiThread
                }
                startActivity(intent)
            } catch (e: Exception) { js("window.hydraSystemAssistantUnavailable?.()") }
        }
        @JavascriptInterface fun systemAssistantSettings() = runOnUiThread {
            try { startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
            catch (e: Exception) {
                try { startActivity(Intent(Settings.ACTION_SETTINGS)) }
                catch (ignored: Exception) { js("window.hydraNotice('Open Android Settings > Default apps > Digital assistant')") }
            }
        }
        @JavascriptInterface fun defaultHome() = runOnUiThread { chooseHome() }
        @JavascriptInterface fun isDefaultHome(): Boolean = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),0)?.activityInfo?.packageName == packageName
        @JavascriptInterface fun cancel() = runOnUiThread { tts?.stop() }
        @JavascriptInterface fun listen() = runOnUiThread {
            try { startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PROMPT,"Ask HYDRA"),voiceRequest) }
            catch(e:Exception) { js("window.hydraVoice('','Voice recognition unavailable. Type instead.')") }
        }
        @JavascriptInterface fun command(text:String, id:Int, speak:Boolean) = runOnUiThread {
            val q=text.trim(); val name=q.replace(Regex("^(open|launch|start)\\s+",RegexOption.IGNORE_CASE),"").trim()
            if(q.length>500) { result(id,"Command too long","Use a shorter command.",speak); return@runOnUiThread }
            try {
                val match=apps().filter { it.label.toString().equals(name,true) }
                when {
                    match.size==1 -> { val ok=launch(match[0].componentName.flattenToString()); result(id,if(ok) "App launch requested" else "App unavailable",if(ok) "Opening ${match[0].label}." else "Unable to open that app.",false) }
                    match.size>1 -> result(id,"Multiple matches","Select the app from Applications.",speak)
                    q.equals("time",true) || q.equals("what time is it",true) -> result(id,"Current time",java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date()),speak)
                    else -> result(id,"Local mode","Try Open YouTube, Open Settings, or a theme command. Existing HYDRA AI backend is not connected yet.",speak)
                }
            } catch(e:Exception) { result(id,"Command failed","Unable to complete this local action.",false) }
        }
    }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==voiceRequest) { val text=if(resultCode==RESULT_OK) data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty() else ""; js("window.hydraVoice(${quote(text)},${quote(if(text.isBlank()) "No speech received" else "")})") }
    }
    override fun onNewIntent(intent:Intent) { super.onNewIntent(intent); js("window.hydraGoHome?.()") }
    override fun onResume() { super.onResume(); if(::web.isInitialized) { web.onResume(); js("window.hydraRefreshHome?.()") } }
    override fun onPause() { if(::web.isInitialized) { js("window.hydraCancelGestures?.()"); web.onPause() }; super.onPause() }
    @Deprecated("Legacy back handling for local UI") override fun onBackPressed() { js("window.hydraBack?.()") }
    override fun onDestroy() { ready=false; worker.shutdownNow(); tts?.stop(); tts?.shutdown(); web.removeJavascriptInterface("HydraNative"); web.destroy(); super.onDestroy() }
}
