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
    private fun button(text:String,action:()->Unit):Button=Button(this).apply { this.text=text; isAllCaps=false; setOnClickListener { action() } }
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
        top.addView(button("Back"){finish()})
        top.addView(label("Widgets",24f),LinearLayout.LayoutParams(0,-2,1f))
        top.addView(button("Add"){chooseProvider()})
        root.addView(top)
        root.addView(label(if(intent.getBooleanExtra("desktopPick",false)) "Choose an existing widget or tap Add. The widget will be placed on your desktop." else "Your native Android widgets. Tap Add to choose a supported widget.",13f))
        content=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        val scroll=ScrollView(this).apply { addView(content);isFillViewport=true }
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root);root.requestApplyInsets();render()
    }
    override fun onStart() { super.onStart();runCatching{host.startListening()};render() }
    override fun onStop() { runCatching{host.stopListening()};super.onStop() }
    override fun onSaveInstanceState(outState:Bundle) { outState.putInt("pendingId",pendingId);super.onSaveInstanceState(outState) }
    private fun render() {
        content.removeAllViews()
        val valid=ids().filter{manager.getAppWidgetInfo(it)!=null}
        if(valid!=ids())persist(valid)
        if(valid.isEmpty())content.addView(label("No widgets yet. Add a clock, calendar or another installed app widget.",15f))
        for(id in valid) {
            val info=manager.getAppWidgetInfo(id) ?: continue
            val card=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(10),dp(8),dp(10),dp(10));background=GradientDrawable().apply{setColor(0x302f5464);cornerRadius=dp(15).toFloat();setStroke(dp(1),0x5075a8b5)} }
            val row=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL;gravity=android.view.Gravity.CENTER_VERTICAL }
            row.addView(label(info.loadLabel(packageManager),14f),LinearLayout.LayoutParams(0,-2,1f))
            if(intent.getBooleanExtra("desktopPick",false)) row.addView(button("Place"){returnWidget(id)}) else row.addView(button("Remove"){AlertDialog.Builder(this).setMessage("Remove this widget?").setNegativeButton("Cancel",null).setPositiveButton("Remove"){_,_->runCatching{host.deleteAppWidgetId(id)};persist(ids().filter{it!=id});render()}.show()})
            card.addView(row)
            try {
                val view=host.createView(this,id,info)
                val height=info.minHeight.div(resources.displayMetrics.density).toInt().coerceIn(100,320)
                val width=(resources.displayMetrics.widthPixels/resources.displayMetrics.density).toInt().minus(56).coerceAtLeast(100)
                view.updateAppWidgetSize(null,width,height,width,height)
                card.addView(view,LinearLayout.LayoutParams(-1,dp(height)))
            }catch(e:Exception){card.addView(label("Widget unavailable",12f))}
            content.addView(card,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(12)})
        }
    }
    private fun chooseProvider() {
        if(pendingId!=AppWidgetManager.INVALID_APPWIDGET_ID){Toast.makeText(this,"Finish the current widget setup first",Toast.LENGTH_SHORT).show();return}
        val providers=manager.installedProviders.sortedBy { it.loadLabel(packageManager).lowercase() }
        if(providers.isEmpty()){Toast.makeText(this,"No supported widgets installed",Toast.LENGTH_SHORT).show();return}
        AlertDialog.Builder(this).setTitle("Choose a widget").setItems(providers.map{it.loadLabel(packageManager)}.toTypedArray()){_,index->bind(providers[index])}.setNegativeButton("Cancel",null).show()
    }
    private fun bind(info:AppWidgetProviderInfo) {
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
