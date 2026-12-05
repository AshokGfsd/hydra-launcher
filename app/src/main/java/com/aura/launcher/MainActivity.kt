package com.aura.launcher

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import org.json.JSONObject
import java.io.File

/**
 * The Home screen. It is a thin native shell around the bundled web UI (assets/index.html):
 * the web page draws everything, this class gives it real apps, real launching and real system hooks.
 */
class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var repo: AppRepository

    private val ui = Handler(Looper.getMainLooper())
    private var pageReady = false
    private var insetTop = 0
    private var insetBottom = 0
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            scheduleRefresh()
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            pushBattery(intent)
        }
    }

    private val refreshApps = Runnable {
        repo.invalidate()
        Thread {
            repo.json() // rebuild off the UI thread so the JS call below is instant
            runOnUiThread { js("window.__nativeAppsChanged&&window.__nativeAppsChanged()") }
        }.start()
    }

    // ───────────────────────────── lifecycle ─────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = AppRepository(applicationContext)
        Thread { repo.json() }.start() // warm the app/icon cache while the WebView starts up

        setupWindow()
        root = FrameLayout(this)
        web = WebView(this)
        root.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        setupInsets()
        setupWebView()
        registerReceivers()
        web.loadUrl(PAGE)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Pressing Home while we are already on screen: close menus and return to the home page.
        if (intent.action == Intent.ACTION_MAIN && pageReady) js("window.__nativeHome&&window.__nativeHome()")
    }

    @Suppress("OVERRIDE_DEPRECATION")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // A launcher never closes. The page decides what Back means (close a sheet, leave edit mode, …).
        js("window.__nativeBack&&window.__nativeBack()")
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(packageReceiver)
            unregisterReceiver(batteryReceiver)
        } catch (e: Exception) {
            // already unregistered
        }
        root.removeAllViews()
        web.destroy()
        super.onDestroy()
    }

    // ───────────────────────────── window and WebView ─────────────────────────────

    @Suppress("DEPRECATION")
    private fun setupWindow() {
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.parseColor("#0A1226")))
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
    }

    /** Tells the page how tall the status bar / gesture bar are, and resizes it above the keyboard. */
    @Suppress("DEPRECATION")
    private fun setupInsets() {
        window.decorView.setOnApplyWindowInsetsListener { _, insets ->
            val top: Int
            var bottom: Int
            var keyboard = 0
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                top = bars.top
                bottom = bars.bottom
                if (insets.isVisible(WindowInsets.Type.ime())) {
                    keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom
                    bottom = 0
                }
            } else {
                top = insets.systemWindowInsetTop
                bottom = insets.stableInsetBottom
                if (insets.systemWindowInsetBottom > bottom) {
                    keyboard = insets.systemWindowInsetBottom
                    bottom = 0
                }
            }
            root.setPadding(0, 0, 0, keyboard)
            insetTop = top
            insetBottom = bottom
            pushInsets()
            insets
        }
    }

    private fun setupWebView() {
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        WebView.setWebContentsDebuggingEnabled(debuggable)

        web.setBackgroundColor(Color.parseColor("#0A1226"))
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.isVerticalScrollBarEnabled = false
        web.isHorizontalScrollBarEnabled = false
        web.isLongClickable = false
        web.isHapticFeedbackEnabled = false
        web.setOnLongClickListener { true } // no text-selection menu on long-press

        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true // layout and settings are saved in localStorage
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            textZoom = 100
        }

        web.addJavascriptInterface(NativeBridge(this, repo), "AuraNative")

        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                pageReady = true
                pushInsets()
                pushBattery(null)
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return true
                if (uri.scheme == "file") return false
                // Never navigate the launcher page away; open links in the browser instead.
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                    // no browser installed
                }
                return true
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                recreate()
                return true
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: WebChromeClient.FileChooserParams?
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                val wanted = params?.acceptTypes?.firstOrNull { !it.isNullOrBlank() }
                val type = if (wanted != null && wanted.contains('/')) wanted else "*/*"
                val intent = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type)
                return try {
                    startActivityForResult(intent, REQ_FILE)
                    true
                } catch (e: Exception) {
                    fileCallback = null
                    callback?.onReceiveValue(null)
                    false
                }
            }
        }
    }

    private fun registerReceivers() {
        val pkgFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        register(packageReceiver, pkgFilter)
        register(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }

    private fun register(r: BroadcastReceiver, f: IntentFilter) {
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(r, f)
    }

    // ───────────────────────────── talking to the page ─────────────────────────────

    private fun js(code: String) {
        if (!pageReady) return
        web.evaluateJavascript(code, null)
    }

    private fun pushInsets() {
        val d = resources.displayMetrics.density
        js("window.__setInsets&&window.__setInsets(${insetTop / d},${insetBottom / d})")
    }

    private fun scheduleRefresh() {
        ui.removeCallbacks(refreshApps)
        ui.postDelayed(refreshApps, 700) // several broadcasts arrive for one install: batch them
    }

    private fun pushBattery(i: Intent?) {
        val (level, charging) = readBattery(i)
        js("window.__nativeBattery&&window.__nativeBattery($level,$charging)")
    }

    private fun readBattery(i: Intent?): Pair<Int, Boolean> {
        val intent = i ?: registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else 100
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return Pair(pct, charging)
    }

    // ───────────────────────────── calls from NativeBridge ─────────────────────────────

    fun batteryJson(): String {
        val (level, charging) = readBattery(null)
        return JSONObject().put("level", level).put("charging", charging).toString()
    }

    fun launchPackage(pkg: String) {
        val intent = packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) {
            toast("Can't open this app")
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            startActivity(intent)
        } catch (e: Exception) {
            toast("Can't open this app")
        }
    }

    fun openAppInfo(pkg: String) {
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            toast("App info isn't available")
        }
    }

    fun uninstallPackage(pkg: String) {
        try {
            // Android always shows its own confirmation; the launcher refreshes itself when the app is gone.
            startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")))
        } catch (e: Exception) {
            toast("Can't uninstall this app")
        }
    }

    @Suppress("DEPRECATION")
    fun vibrate(ms: Int) {
        try {
            val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            val len = ms.coerceIn(1, 60).toLong()
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(len, VibrationEffect.DEFAULT_AMPLITUDE)) else v.vibrate(len)
        } catch (e: Exception) {
            // no vibrator
        }
    }

    fun saveText(name: String, mime: String, text: String): String {
        val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safe)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return "Could not save the backup"
                contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                "Backup saved in Downloads"
            } else {
                val dir = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: filesDir
                val f = File(dir, safe)
                f.writeText(text)
                "Backup saved to ${f.absolutePath}"
            }
        } catch (e: Exception) {
            "Could not save the backup"
        }
    }

    // Voice: the phone's own speech recogniser (no microphone permission needed for this route).
    fun hasSpeech(): Boolean = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(packageManager) != null

    fun startSpeech() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask AURA…")
        }
        try {
            startActivityForResult(intent, REQ_SPEECH)
        } catch (e: Exception) {
            js("window.__nativeSpeech&&window.__nativeSpeech(null)")
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    // ───────────────────────────── results ─────────────────────────────

    @Suppress("OVERRIDE_DEPRECATION")
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_FILE -> {
                fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
                fileCallback = null
            }
            REQ_SPEECH -> {
                val text = if (resultCode == RESULT_OK) {
                    data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                } else null
                val arg = if (text == null) "null" else JSONObject.quote(text)
                js("window.__nativeSpeech&&window.__nativeSpeech($arg)")
            }
        }
    }

    companion object {
        private const val PAGE = "file:///android_asset/index.html"
        private const val REQ_FILE = 71
        private const val REQ_SPEECH = 72
    }
}
