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
    private val wallpaperRequest = 21
    private var rootView: FrameLayout? = null
    private val desktopHost by lazy { android.appwidget.AppWidgetHost(this,404) }
    private val desktopManager by lazy { android.appwidget.AppWidgetManager.getInstance(this) }
    private val desktopViews=mutableMapOf<Int,DesktopWidgetFrame>()
    private val desktopSizes=mutableMapOf<Int,Pair<Int,Int>>()
    private val desktopWidgetRequest=61
    private var desktopActive=false
    private var pendingDesktopWidget=0
    private var pendingBackup:String?=null
    private val backupRequest=71
    private inner class DesktopWidgetFrame(val widgetId:Int,val widget:android.appwidget.AppWidgetHostView):FrameLayout(this@MainActivity) {
        var editMode=false
        private var downX=0f
        private var downY=0f
        private var fired=false
        private var downEvent:android.view.MotionEvent?=null
        private val hold=Runnable {
            val ev=downEvent ?: return@Runnable
            if(editMode||visibility!=android.view.View.VISIBLE)return@Runnable
            fired=true
            val cancel=android.view.MotionEvent.obtain(ev);cancel.action=android.view.MotionEvent.ACTION_CANCEL
            super.dispatchTouchEvent(cancel);cancel.recycle()
            js("window.hydraWidgetEdit?.("+widgetId+")")
        }
        init { addView(widget,LayoutParams(-1,-1));isClickable=true }
        fun cancelHold(){removeCallbacks(hold);downEvent?.recycle();downEvent=null}
        override fun dispatchTouchEvent(event:android.view.MotionEvent):Boolean {
            if(editMode){cancelHold();return false}
            when(event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {cancelHold();fired=false;downX=event.x;downY=event.y;downEvent=android.view.MotionEvent.obtain(event);postDelayed(hold,android.view.ViewConfiguration.getLongPressTimeout().toLong())}
                android.view.MotionEvent.ACTION_MOVE -> if(kotlin.math.abs(event.x-downX)>android.view.ViewConfiguration.get(context).scaledTouchSlop||kotlin.math.abs(event.y-downY)>android.view.ViewConfiguration.get(context).scaledTouchSlop)cancelHold()
                android.view.MotionEvent.ACTION_POINTER_DOWN -> cancelHold()
                android.view.MotionEvent.ACTION_UP,android.view.MotionEvent.ACTION_CANCEL -> {cancelHold();if(fired){fired=false;return true}}
            }
            if(fired)return true
            return super.dispatchTouchEvent(event)
        }
        override fun onDetachedFromWindow(){cancelHold();super.onDetachedFromWindow()}
    }
    private fun hideDesktopWidgets() { desktopViews.values.forEach { it.cancelHold();it.visibility=android.view.View.GONE } }
    private fun widgetInfo(id:Int):JSONObject? {
        val known=getSharedPreferences("hydra-native-widgets",MODE_PRIVATE).getString("ids","").orEmpty().split(',').mapNotNull { it.toIntOrNull() }
        if(id !in known)return null
        val info=desktopManager.getAppWidgetInfo(id) ?: return null
        val density=resources.displayMetrics.density
        fun dpValue(px:Int)=kotlin.math.ceil(px/density.toDouble()).toInt().coerceAtLeast(0)
        val rx=info.resizeMode and android.appwidget.AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0
        val ry=info.resizeMode and android.appwidget.AppWidgetProviderInfo.RESIZE_VERTICAL != 0
        return JSONObject().put("id",id).put("name",info.loadLabel(packageManager)).put("width",dpValue(info.minWidth).coerceAtLeast(1)).put("height",dpValue(info.minHeight).coerceAtLeast(1))
            .put("resizeX",rx).put("resizeY",ry).put("minW",dpValue(if(rx&&info.minResizeWidth>0)minOf(info.minWidth,info.minResizeWidth) else info.minWidth)).put("minH",dpValue(if(ry&&info.minResizeHeight>0)minOf(info.minHeight,info.minResizeHeight) else info.minHeight))
            .put("maxW",if(Build.VERSION.SDK_INT>=31)dpValue(info.maxResizeWidth) else 0).put("maxH",if(Build.VERSION.SDK_INT>=31)dpValue(info.maxResizeHeight) else 0)
            .put("targetW",if(Build.VERSION.SDK_INT>=31)info.targetCellWidth else 0).put("targetH",if(Build.VERSION.SDK_INT>=31)info.targetCellHeight else 0)
    }
    private fun sendPendingWidget() { if(ready && pendingDesktopWidget>0) { val id=pendingDesktopWidget;pendingDesktopWidget=0;widgetInfo(id)?.let { js("window.hydraWidgetAdded?.("+it+")") } } }
    private fun placeDesktopWidgets(payload:String) {
        if(!desktopActive||payload.length>25000){hideDesktopWidgets();return}
        val root=rootView ?: return
        try {
            val data=JSONObject(payload);val width=data.getDouble("width")
            if(!width.isFinite()||width<=0||web.width<=0){hideDesktopWidgets();return}
            val scale=web.width/width
            val editing=data.optBoolean("editing",false)
            val items=data.getJSONArray("widgets");val shown=mutableSetOf<Int>()
            for(i in 0 until minOf(items.length(),50)) {
                val item=items.getJSONObject(i);val id=item.getInt("id")
                if(id in shown||widgetInfo(id)==null)continue
                val info=desktopManager.getAppWidgetInfo(id) ?: continue
                val x=(item.getDouble("x")*scale).toInt();val y=(item.getDouble("y")*scale).toInt();val w=(item.getDouble("w")*scale).toInt();val h=(item.getDouble("h")*scale).toInt()
                if(x<0||y<0||w<=0||h<=0||x+w>web.width+2||y+h>web.height+2)continue
                val frame=desktopViews.getOrPut(id){
                    DesktopWidgetFrame(id,desktopHost.createView(this,id,info)).also { root.addView(it) }
                }
                val inset=if(editing)minOf((7*scale).toInt(),w/8,h/8) else 0
                val topInset=if(editing)minOf((27*scale).toInt(),h/3) else 0
                val bottomInset=if(editing)minOf((26*scale).toInt(),h/3) else 0
                val lp=frame.layoutParams as? FrameLayout.LayoutParams
                val nw=(w-2*inset).coerceAtLeast(1);val nh=(h-topInset-bottomInset).coerceAtLeast(1)
                if(lp==null||lp.width!=nw||lp.height!=nh||lp.leftMargin!=x+inset||lp.topMargin!=y+topInset){
                    frame.layoutParams=FrameLayout.LayoutParams(nw,nh).apply { leftMargin=x+inset;topMargin=y+topInset }
                }
                frame.editMode=editing
                if(editing){frame.cancelHold();frame.importantForAccessibility=android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS}
                else frame.importantForAccessibility=android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                val density=resources.displayMetrics.density;val size=Pair((w/density).toInt().coerceAtLeast(1),(h/density).toInt().coerceAtLeast(1))
                if(!editing&&desktopSizes[id]!=size){
                    if(Build.VERSION.SDK_INT>=31)frame.widget.updateAppWidgetSize(Bundle(),listOf(android.util.SizeF(size.first.toFloat(),size.second.toFloat())))
                    else frame.widget.updateAppWidgetSize(null,size.first,size.second,size.first,size.second)
                    desktopSizes[id]=size
                }
                frame.visibility=android.view.View.VISIBLE;shown.add(id)
            }
            for((id,frame) in desktopViews)if(id !in shown){frame.cancelHold();frame.visibility=android.view.View.GONE}
        } catch(e:Exception) { hideDesktopWidgets() }
    }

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
                override fun onPageFinished(view: WebView, url: String) { if (url == assetUrl) { ready = true; val fontCss=runCatching{assets.open("aura-fonts.css").bufferedReader().use{it.readText()}}.getOrDefault("");if(fontCss.isNotEmpty())js("(function(){var s=document.createElement('style');s.textContent="+quote(fontCss)+";document.head.append(s);})();");js(assets.open("aura-android.js").bufferedReader().use { it.readText() });js("window.hydraRefreshHome?.();window.hydraRefreshWidgets?.()");sendPendingWidget() } }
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
    private fun searchPermission(scope:String): String? = when(scope) {
        "contacts" -> android.Manifest.permission.READ_CONTACTS
        "audio" -> if(Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO else android.Manifest.permission.READ_EXTERNAL_STORAGE
        else -> null
    }
    private fun hasSearchPermission(scope:String): Boolean = searchPermission(scope)?.let { checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED } ?: false
    private fun wallpaperData(): String {
        val file=java.io.File(filesDir,"workspace-wallpaper.jpg")
        return if(file.isFile && file.length() <= 2500000) "data:image/jpeg;base64," + Base64.encodeToString(file.readBytes(),Base64.NO_WRAP) else ""
    }
    private fun importWallpaper(uri:android.net.Uri) {
        worker.execute {
            try {
                val bounds=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
                contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it,null,bounds) }
                require(bounds.outWidth>0 && bounds.outHeight>0)
                var sample=1
                while(bounds.outWidth/sample>1600 || bounds.outHeight/sample>2000) sample*=2
                val options=android.graphics.BitmapFactory.Options().apply { inSampleSize=sample }
                val bitmap=contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it,null,options) } ?: error("Invalid image")
                try {
                    val temp=java.io.File(filesDir,"workspace-wallpaper.tmp")
                    temp.outputStream().use { require(bitmap.compress(Bitmap.CompressFormat.JPEG,82,it)) }
                    require(temp.length() <= 2500000)
                    val dest=java.io.File(filesDir,"workspace-wallpaper.jpg")
                    require(temp.renameTo(dest))
                } finally { bitmap.recycle() }
                val data=wallpaperData()
                runOnUiThread { js("window.hydraWallpaper?.("+quote(data)+",true)") }
            } catch(e:Exception) { runOnUiThread { js("window.hydraNotice('Unable to load selected image')") } }
        }
    }
    private fun localSearch(query:String,scope:String,token:Int) {
        if(query.length !in 2..120 || !hasSearchPermission(scope)) { runOnUiThread { js("window.hydraLocalSearch?.("+token+","+quote(scope)+",[])") }; return }
        worker.execute {
            val result=JSONArray()
            try {
                if(scope=="contacts") {
                    val uri=android.net.Uri.withAppendedPath(android.provider.ContactsContract.Contacts.CONTENT_FILTER_URI,android.net.Uri.encode(query))
                    contentResolver.query(uri,arrayOf(android.provider.ContactsContract.Contacts._ID,android.provider.ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),null,null,android.provider.ContactsContract.Contacts.DISPLAY_NAME_PRIMARY+" ASC")?.use { cursor ->
                        while(result.length()<25 && cursor.moveToNext()) result.put(JSONObject().put("id",cursor.getLong(0).toString()).put("name",cursor.getString(1).orEmpty()))
                    }
                } else if(scope=="audio") {
                    val uri=android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    val title=android.provider.MediaStore.Audio.Media.TITLE
                    contentResolver.query(uri,arrayOf(android.provider.MediaStore.Audio.Media._ID,title),"$title LIKE ?",arrayOf("%$query%"),"$title ASC")?.use { cursor ->
                        while(result.length()<25 && cursor.moveToNext()) result.put(JSONObject().put("id",cursor.getLong(0).toString()).put("name",cursor.getString(1).orEmpty()))
                    }
                }
            } catch(e:Exception) { /* permission revoked or provider unavailable */ }
            runOnUiThread { js("window.hydraLocalSearch?.("+token+","+quote(scope)+","+result+")") }
        }
    }
    inner class Bridge {
        @JavascriptInterface fun deviceState():String {
            val battery=registerReceiver(null,android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level=battery?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL,-1)?:-1
            val scale=battery?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE,100)?:100
            val status=battery?.getIntExtra(android.os.BatteryManager.EXTRA_STATUS,-1)?:-1
            val mem=android.app.ActivityManager.MemoryInfo()
            getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(mem)
            val storage=android.os.StatFs(filesDir.absolutePath)
            return JSONObject().put("battery",if(level>=0&&scale>0)level*100/scale else -1).put("charging",status==android.os.BatteryManager.BATTERY_STATUS_CHARGING||status==android.os.BatteryManager.BATTERY_STATUS_FULL).put("model",Build.MODEL).put("memory",mem.totalMem).put("storage",storage.totalBytes).toString()
        }
        @JavascriptInterface fun openQuickSetting(key:String) = runOnUiThread {
            val action=when(key){
                "wifi" -> Settings.ACTION_WIFI_SETTINGS
                "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
                "dnd" -> Settings.ACTION_SOUND_SETTINGS
                "flash" -> Settings.ACTION_SETTINGS
                else -> return@runOnUiThread
            }
            try{startActivity(Intent(action))}catch(e:Exception){js("window.hydraNotice('Setting unavailable on this device')")}
        }
        @JavascriptInterface fun exportAuraBackup(data:String) = runOnUiThread {
            if(data.length>4000000)return@runOnUiThread
            pendingBackup=data
            try{startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE,"aura-launcher-backup.json"),backupRequest)}
            catch(e:Exception){pendingBackup=null;js("window.hydraNotice('Backup destination unavailable')")}
        }
        @JavascriptInterface fun importAuraBackup() = runOnUiThread {
            try{startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json"),72)}
            catch(e:Exception){js("window.hydraNotice('Backup picker unavailable')")}
        }
        @JavascriptInterface fun speakAura(text:String) = runOnUiThread {
            if(ttsReady&&text.length<=1000)tts?.speak(text,TextToSpeech.QUEUE_FLUSH,null,"aura-response")
        }

        @JavascriptInterface fun pickDesktopWidget(theme:String) = runOnUiThread {
            hideDesktopWidgets()
            startActivityForResult(Intent(this@MainActivity,WidgetActivity::class.java).putExtra("theme",theme.take(12)).putExtra("desktopPick",true),desktopWidgetRequest)
        }
        @JavascriptInterface fun syncDesktopWidgets(payload:String) = runOnUiThread { placeDesktopWidgets(payload) }
        @JavascriptInterface fun desktopWidgetMetadata():String {
            val result=JSONArray()
            getSharedPreferences("hydra-native-widgets",MODE_PRIVATE).getString("ids","").orEmpty().split(',').mapNotNull{it.toIntOrNull()}.distinct().take(100).forEach { id -> widgetInfo(id)?.let{result.put(it)} }
            return result.toString()
        }
        @JavascriptInterface fun deleteDesktopWidget(id:Int) = runOnUiThread {
            if(widgetInfo(id)==null)return@runOnUiThread
            desktopViews.remove(id)?.let{rootView?.removeView(it)};desktopSizes.remove(id)
            val storage=getSharedPreferences("hydra-native-widgets",MODE_PRIVATE)
            try { desktopHost.deleteAppWidgetId(id);storage.edit().putString("ids",storage.getString("ids","").orEmpty().split(',').filter{it.toIntOrNull()!=id}.joinToString(",")).apply() }
            catch(e:Exception){js("window.hydraNotice('Widget removed from desktop; instance deletion unavailable')")}
        }

        @JavascriptInterface fun openWidgets(theme:String) = runOnUiThread {
            startActivity(Intent(this@MainActivity,WidgetActivity::class.java).putExtra("theme",theme.take(12)))
        }

        @JavascriptInterface fun pickWallpaper() = runOnUiThread {
            try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"),wallpaperRequest) }
            catch(e:Exception) { js("window.hydraNotice('Image picker unavailable')") }
        }
        @JavascriptInterface fun loadWallpaper() {
            worker.execute { val data=runCatching { wallpaperData() }.getOrDefault(""); runOnUiThread { js("window.hydraWallpaper?.("+quote(data)+",false)") } }
        }
        @JavascriptInterface fun requestSearchPermission(scope:String) = runOnUiThread {
            val permission=searchPermission(scope) ?: return@runOnUiThread
            if(hasSearchPermission(scope)) js("window.hydraSearchPermission?.("+quote(scope)+",true)")
            else requestPermissions(arrayOf(permission),if(scope=="contacts") 31 else 32)
        }
        @JavascriptInterface fun searchLocal(query:String,scope:String,token:Int) = localSearch(query.trim(),scope,token)
        @JavascriptInterface fun openLocalResult(scope:String,id:String) = runOnUiThread {
            try {
                require(hasSearchPermission(scope))
                val value=id.toLongOrNull() ?: error("Invalid item")
                require(value>0)
                val base=when(scope) {
                    "contacts" -> android.provider.ContactsContract.Contacts.CONTENT_URI
                    "audio" -> android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    else -> error("Invalid scope")
                }
                val uri=android.content.ContentUris.withAppendedId(base,value)
                val intent=Intent(Intent.ACTION_VIEW,uri)
                if(scope=="audio") intent.setDataAndType(uri,"audio/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(intent)
            } catch(e:Exception) { js("window.hydraNotice('Unable to open search result')") }
        }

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
        if(requestCode==backupRequest){
            val content=pendingBackup;pendingBackup=null
            if(resultCode==RESULT_OK&&content!=null)data?.data?.let { uri ->
                worker.execute{
                    val ok=runCatching{contentResolver.openOutputStream(uri)?.use{it.write(content.toByteArray(Charsets.UTF_8))}?:error("No output")}.isSuccess
                    runOnUiThread{js("window.hydraNotice("+quote(if(ok)"Backup exported" else "Backup export failed")+")")}
                }
            };return
        }
        if(requestCode==72){
            if(resultCode==RESULT_OK)data?.data?.let{uri->worker.execute{
                val content=runCatching{contentResolver.openInputStream(uri)?.use{stream->
                    val out=ByteArrayOutputStream();val buffer=ByteArray(8192)
                    while(true){val n=stream.read(buffer);if(n<0)break;require(out.size()+n<=4000000);out.write(buffer,0,n)}
                    out.toString("UTF-8")
                }}.getOrNull()
                runOnUiThread{if(content!=null)js("window.auraImportBackup?.("+quote(content)+")") else js("window.hydraNotice('Invalid backup file')")}
            }};return
        }
        if(requestCode==desktopWidgetRequest) { if(resultCode==RESULT_OK) { pendingDesktopWidget=data?.getIntExtra("desktopWidgetId",0)?:0;sendPendingWidget() };return }
        if(requestCode==wallpaperRequest && resultCode==RESULT_OK) { data?.data?.let { importWallpaper(it) }; return }
        if(requestCode==voiceRequest) { val text=if(resultCode==RESULT_OK) data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty() else ""; js("window.hydraVoice(${quote(text)},${quote(if(text.isBlank()) "No speech received" else "")})") }
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==31 || requestCode==32) {
            val scope=if(requestCode==31) "contacts" else "audio"
            js("window.hydraSearchPermission?.("+quote(scope)+","+hasSearchPermission(scope)+")")
        }
    }
    override fun onNewIntent(intent:Intent) { super.onNewIntent(intent); js("window.hydraGoHome?.()") }
    override fun onResume() { super.onResume();desktopActive=true;runCatching{desktopHost.startListening()}; if(::web.isInitialized) { web.onResume(); js("window.hydraRefreshHome?.();window.hydraRefreshWidgets?.()");sendPendingWidget() } }
    override fun onPause() { desktopActive=false;hideDesktopWidgets();runCatching{desktopHost.stopListening()};if(::web.isInitialized) { js("window.hydraCancelGestures?.()"); web.onPause() }; super.onPause() }
    @Deprecated("Legacy back handling for local UI") override fun onBackPressed() { js("window.hydraBack?.()") }
    override fun onDestroy() { ready=false; worker.shutdownNow(); tts?.stop(); tts?.shutdown(); web.removeJavascriptInterface("HydraNative"); web.destroy(); super.onDestroy() }
}
