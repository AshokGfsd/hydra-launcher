package com.hydra.launcher

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** A dedicated, native Android widget dashboard; the WebView desktop keeps its own layout. */
class WidgetActivity : Activity() {
    private lateinit var manager:AppWidgetManager
    private lateinit var host:AppWidgetHost
    private lateinit var content:LinearLayout
    private val prefs by lazy { getSharedPreferences("hydra-native-widgets",MODE_PRIVATE) }
    private var pendingId=AppWidgetManager.INVALID_APPWIDGET_ID
    private val bindRequest=41
    private val configRequest=42
    private val ink=Color.rgb(224,238,246)
    private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
    private fun label(text:String,size:Float):TextView=TextView(this).apply { this.text=text; textSize=size; setTextColor(ink); setPadding(0,dp(8),0,dp(8)) }
    private fun surface(color:Int=0x302f5464, radius:Int=14):GradientDrawable=GradientDrawable().apply{setColor(color);cornerRadius=dp(radius).toFloat();setStroke(dp(1),0x5075a8b5)}
    private fun button(text:String,action:()->Unit):Button=Button(this).apply { this.text=text;isAllCaps=false;textSize=13f;setTextColor(ink);setPadding(dp(14),dp(8),dp(14),dp(8));minWidth=0;minimumWidth=0;minHeight=dp(44);background=surface();setOnClickListener { action() } }
    private lateinit var search:android.widget.EditText
    private var providersMode=true
    private val allProviders by lazy { manager.installedProviders.sortedBy { it.loadLabel(packageManager).lowercase() } }
    private fun preview(info:AppWidgetProviderInfo):android.widget.ImageView=android.widget.ImageView(this).apply {
        scaleType=android.widget.ImageView.ScaleType.FIT_CENTER
        contentDescription="Provider preview for "+info.loadLabel(packageManager)
        setPadding(dp(10),dp(8),dp(10),dp(8))
        setImageDrawable(runCatching{info.loadPreviewImage(this@WidgetActivity,resources.displayMetrics.densityDpi)}.getOrNull())
    }
    private fun providerName(info:AppWidgetProviderInfo):String=runCatching{packageManager.getApplicationLabel(packageManager.getApplicationInfo(info.provider.packageName,0)).toString()}.getOrDefault(info.provider.packageName)
    private fun sizeLabel(info:AppWidgetProviderInfo):String=if(Build.VERSION.SDK_INT>=31&&info.targetCellWidth>0&&info.targetCellHeight>0) "${info.targetCellWidth} × ${info.targetCellHeight} cells" else "${(info.minWidth/resources.displayMetrics.density).toInt()} × ${(info.minHeight/resources.displayMetrics.density).toInt()} dp"

    private fun ids():List<Int> = prefs.getString("ids","").orEmpty().split(',').mapNotNull { it.toIntOrNull() }.distinct()
    private fun persist(ids:List<Int>) { prefs.edit().putString("ids",ids.distinct().joinToString(",")).apply() }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        pendingId=savedInstanceState?.getInt("pendingId",AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        manager=AppWidgetManager.getInstance(this);host=AppWidgetHost(this,404)
        val colors=when(intent.getStringExtra("theme")) {
            "blue" -> intArrayOf(0xff253549.toInt(),0xff090c10.toInt())
            "red" -> intArrayOf(0xff381a25.toInt(),0xff10090d.toInt())
            else -> intArrayOf(0xff173d48.toInt(),0xff080e16.toInt())
        }
        window.statusBarColor=colors[0];window.navigationBarColor=colors[1]
        val root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,colors);setPadding(dp(18),dp(12),dp(18),dp(12)) }
        root.setOnApplyWindowInsetsListener { v,insets ->
            if(Build.VERSION.SDK_INT>=30) { val b=insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout());v.setPadding(dp(18)+b.left,dp(12)+b.top,dp(18)+b.right,dp(12)+b.bottom) }
            insets
        }
        if(Build.VERSION.SDK_INT<35) window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        val top=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL }
        top.addView(button("‹"){finish()}.apply{contentDescription="Back"})
        top.addView(label("Widgets",24f).apply{setPadding(dp(12),0,0,0)},LinearLayout.LayoutParams(0,-2,1f))
        top.addView(button("Saved"){providersMode=!providersMode; (top.getChildAt(2) as Button).text=if(providersMode)"Saved" else "Browse";render()})
        root.addView(top)
        root.addView(label("Choose a widget for your desktop. Provider sizes and resize limits are respected.",13f))
        search=android.widget.EditText(this).apply{hint="Search widgets";setSingleLine(true);setTextColor(ink);setHintTextColor(0xff91a9b6.toInt());setPadding(dp(14),dp(10),dp(14),dp(10));textSize=14f;background=surface(0x182f5464);inputType=android.text.InputType.TYPE_CLASS_TEXT}
        root.addView(search,LinearLayout.LayoutParams(-1,dp(48)).apply{bottomMargin=dp(12)})
        search.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){if(::content.isInitialized)render()}
            override fun afterTextChanged(s:android.text.Editable?){}
        })
        root.isFocusableInTouchMode=true;root.requestFocus()
        content=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        val scroll=ScrollView(this).apply { addView(content);isFillViewport=true }
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root);root.requestApplyInsets();render()
    }
    override fun onResume() { super.onResume();render() }
    override fun onSaveInstanceState(outState:Bundle) { outState.putInt("pendingId",pendingId);super.onSaveInstanceState(outState) }
    private fun render() {
        content.removeAllViews()
        val q=search.text.toString().trim()
        val valid=ids().filter{manager.getAppWidgetInfo(it)!=null}
        if(valid!=ids())persist(valid)
        fun addCard(info:AppWidgetProviderInfo,id:Int?) {
            val card=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(12),dp(10),dp(12),dp(10));background=surface()}
            val row=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=android.view.Gravity.CENTER_VERTICAL}
            val title=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
            title.addView(label(info.loadLabel(packageManager),15f).apply{setPadding(0,0,0,dp(3))})
            title.addView(label(providerName(info)+" · "+sizeLabel(info),11f).apply{setTextColor(0xffa0b9c7.toInt());setPadding(0,0,0,0)})
            row.addView(title,LinearLayout.LayoutParams(0,-2,1f))
            row.addView(button(if(id==null)"Add" else "Place"){if(id==null)bind(info) else returnWidget(id)})
            card.addView(row)
            val height=(info.minHeight/resources.displayMetrics.density).toInt().coerceIn(72,156)
            card.addView(preview(info),LinearLayout.LayoutParams(-1,dp(height)))
            content.addView(card,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(10)})
        }
        val matches:(AppWidgetProviderInfo)->Boolean={info->q.isEmpty()||info.loadLabel(packageManager).contains(q,true)||providerName(info).contains(q,true)}
        if(providersMode){
            val providers=allProviders.filter(matches)
            if(providers.isEmpty())content.addView(label("No matching widgets",15f))
            // Provider previews are static resources; do not bind or instantiate until the user chooses Add.
            providers.take(100).forEach{addCard(it,null)}
        }else{
            val saved=valid.mapNotNull{id->manager.getAppWidgetInfo(id)?.let{Pair(id,it)}}.filter{matches(it.second)}
            if(saved.isEmpty())content.addView(label("No saved widgets match your search",15f))
            saved.forEach{(id,info)->addCard(info,id)}
        }
    }
    private fun bind(info:AppWidgetProviderInfo) {
        if(pendingId!=AppWidgetManager.INVALID_APPWIDGET_ID)return
        try {
            pendingId=host.allocateAppWidgetId()
            if(manager.bindAppWidgetIdIfAllowed(pendingId,info.provider))configureOrFinish()
            else startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,pendingId).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER,info.provider),bindRequest)
        }catch(e:Exception){cancelPending();Toast.makeText(this,"Widget binding unavailable",Toast.LENGTH_SHORT).show()}
    }
    private fun configureOrFinish() {
        val info=manager.getAppWidgetInfo(pendingId)
        if(info==null){cancelPending();return}
        if(info.configure!=null){try{host.startAppWidgetConfigureActivityForResult(this,pendingId,0,configRequest,null)}catch(e:Exception){cancelPending();Toast.makeText(this,"Widget configuration unavailable",Toast.LENGTH_SHORT).show()}}
        else finishPending()
    }
    private fun returnWidget(id:Int) { setResult(RESULT_OK,Intent().putExtra("desktopWidgetId",id));finish() }
    private fun finishPending() { if(pendingId!=AppWidgetManager.INVALID_APPWIDGET_ID){val id=pendingId;persist(ids()+id);pendingId=AppWidgetManager.INVALID_APPWIDGET_ID;if(intent.getBooleanExtra("desktopPick",false))returnWidget(id) else render()} }
    private fun cancelPending() { if(pendingId!=AppWidgetManager.INVALID_APPWIDGET_ID){runCatching{host.deleteAppWidgetId(pendingId)};pendingId=AppWidgetManager.INVALID_APPWIDGET_ID} }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==bindRequest || requestCode==configRequest) {
            if(resultCode!=RESULT_OK){cancelPending();return}
            if(requestCode==bindRequest)configureOrFinish() else finishPending()
        }
    }
}
