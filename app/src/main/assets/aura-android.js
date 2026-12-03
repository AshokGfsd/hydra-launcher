/* Android integration layer. The supplied AURA HTML is unchanged. */
(() => {
'use strict';
if (!window.HydraNative || window.__auraAndroid) return;
window.__auraAndroid=true;
const N=window.HydraNative;
const originalApps=APPS.slice(), template=Object.fromEntries(originalApps.map(a=>[a.id,a]));
const orig={renderAll,renderPages,setPage,launchApp,appIconHTML,folderIconHTML,makeItem,widgetHTML,widgetTap,openWidgetPicker,addWidgetToPage,showResize,openWallpaperPicker,askAura,respondAura,updateBattery,openAura,uninstallApp,showAppInfo};
const aliases={phone:['phone','dialer'],messages:['messages','messaging'],chrome:['chrome'],camera:['camera'],photos:['photos','gallery'],maps:['maps'],clock:['clock'],calendar:['calendar'],calc:['calculator'],files:['files','file manager'],music:['music'],mail:['gmail','mail'],weather:['weather'],notes:['notes','keep'],store:['play store'],wallet:['wallet'],fitness:['fitness'],news:['news'],videos:['youtube','videos'],terminal:['termux','terminal'],recorder:['recorder'],contacts:['contacts'],downloads:['downloads']};
const nativeMap=new Map();
let installedReady=false, voiceContext='aura', widgetTarget=null, nativeTimer=0, widgetSig='', deviceData={}, known=new Set(Array.isArray(S.androidKnown)?S.androidKnown:[]);
const style=document.createElement('style');
style.textContent='.statusbar,.island{display:none!important}.device{position:fixed!important;inset:0!important;width:100%!important;height:100%!important;border-radius:0!important;box-shadow:none!important}.home{padding-top:8px!important}.grid{grid-template-rows:repeat(var(--rows,5),minmax(0,1fr))}.badge{display:none!important}.native-app-img{width:100%;height:100%;object-fit:contain;position:relative;z-index:2}.native-widget-host{width:100%;height:100%;border-radius:24px;overflow:hidden;display:grid;place-items:center;color:var(--dim);font-size:11px;border:1px dashed var(--line)}.native-widget-host.native-visible{border-color:transparent;color:transparent}.native-preview-edit{border-color:var(--accent)}';
document.head.append(style);
function safeId(s){return typeof s==='string'&&/^[a-zA-Z0-9_.$/:-]+$/.test(s)}
function safeImage(s){return typeof s==='string'&&/^data:image\/(?:png|jpeg|webp);base64,[a-zA-Z0-9+/=]+$/.test(s)}
function readDevice(){try{deviceData=JSON.parse(N.deviceState());if(deviceData.battery>=0){batteryLevel=deviceData.battery;batteryCharging=!!deviceData.charging}}catch(_){}}
function updateAppCatalog(items){
 if(!Array.isArray(items))return;
 nativeMap.clear();
 for(const item of items){if(!safeId(item.id)||typeof item.name!=='string')continue;nativeMap.set(item.id,{id:item.id,name:item.name.slice(0,160),glyph:'apps',bg:'linear-gradient(145deg,#334155,#172033)',icon:safeImage(item.icon)?item.icon:'',shortcuts:[]})}
 const migrate=Object.create(null);for(const [key,names] of Object.entries(aliases)){const match=[...nativeMap.values()].find(a=>names.includes(a.name.toLowerCase()));if(match)migrate[key]=match.id}
 const allowed=id=>id==='aura'||id==='settings'||nativeMap.has(id);
 const mapId=id=>migrate[id]||id;
 function convert(it){if(!it||typeof it!=='object')return null;if(it.kind==='app'){it.app=mapId(it.app);return allowed(it.app)?it:null}if(it.kind==='folder'){it.apps=(it.apps||[]).map(mapId).filter(allowed);return it.apps.length?it:null}if(it.kind==='widget')return it;return null}
 for(const p of S.pages)for(const [key,it] of Object.entries(p.cells)){const next=convert(it);if(!next)delete p.cells[key]}
 S.dock=S.dock.map(convert).filter(Boolean);S.hidden=S.hidden.map(mapId).filter(allowed);S.removed=S.removed.map(mapId).filter(allowed);S.recentApps=S.recentApps.map(mapId).filter(allowed);
 APPS.splice(0,APPS.length,template.settings,template.aura,...nativeMap.values());
 for(const key of Object.keys(APP_MAP))delete APP_MAP[key];for(const a of APPS)APP_MAP[a.id]=a;
 const seen=new Set(S.dock.flatMap(it=>it.kind==='folder'?it.apps:it.kind==='app'?[it.app]:[]));
 for(const p of S.pages)for(const it of Object.values(p.cells)){if(it.kind==='app')seen.add(it.app);else if(it.kind==='folder')it.apps.forEach(id=>seen.add(id))}
 for(const a of nativeMap.values()){if(seen.has(a.id)||S.hidden.includes(a.id)||S.removed.includes(a.id)||known.has(a.id)||!S.settings.autoAdd)continue;
 let spot=null,pi=0;for(;pi<S.pages.length;pi++){spot=findFree(pi);if(spot)break}
 if(!spot){S.pages.push({id:uid(),name:'Page '+(S.pages.length+1),cells:{}});spot={r:1,c:1}}
 S.pages[pi].cells[spot.r+','+spot.c]={uid:uid(),kind:'app',app:a.id};seen.add(a.id)}
 known=new Set(nativeMap.keys());S.androidKnown=[...known];installedReady=true;save();renderAll();
 if($('#drawer').classList.contains('open'))renderDrawer();
}
window.hydraApps=updateAppCatalog;
window.hydraAppsError=msg=>toast(msg);
window.hydraNotice=msg=>toast(msg);
window.hydraRefreshHome=()=>{N.loadApps();readDevice()};
appIconHTML=function(id,custom){const a=nativeMap.get(id);return a?.icon&&!custom?'<span class="app-ic"><img class="native-app-img" alt="" src="'+a.icon+'"></span>':orig.appIconHTML(id,custom)};
folderIconHTML=function(item){return '<span class="folder-ic">'+Array.from({length:4},(_,i)=>{const id=item.apps?.[i],a=nativeMap.get(id);return !id?'<span class="mini empty"></span>':a?.icon?'<span class="mini"><img class="native-app-img" alt="" src="'+a.icon+'"></span>':'<span class="mini" style="--bg:'+appOf(id).bg+'">'+iconSVG(appOf(id).glyph)+'</span>'}).join('')+'</span>'};
launchApp=function(id){if(id==='aura'||id==='settings')return orig.launchApp(id);if(!nativeMap.has(id)){const a=[...nativeMap.values()].find(a=>(aliases[id]||[]).includes(a.name.toLowerCase()));if(a)id=a.id;else{toast('App is not installed');return}}S.recentApps=[id,...S.recentApps.filter(x=>x!==id)].slice(0,12);save();closeDrawer();closeSearch();closeFolder();closeContext();N.launchApp(id)};
uninstallApp=function(id){if(nativeMap.has(id)){closeContext();N.uninstallApp(id)}else toast('This launcher shortcut cannot be uninstalled')};
showAppInfo=function(item){if(nativeMap.has(item.app))N.appInfo(item.app);else orig.showAppInfo(item)};
toggleQuick=function(key){if(['wifi','bluetooth','flash','dnd'].includes(key)){N.openQuickSetting(key);toast('Use Android settings to change this control.')}};
readDevice();
updateBattery=function(){readDevice();document.querySelectorAll('.batt-w .pct').forEach(el=>el.innerHTML=batteryLevel+'<small>%</small>');document.querySelectorAll('.batt-w .track i').forEach(el=>el.style.width=batteryLevel+'%');document.querySelectorAll('.batt-w .meta').forEach(el=>el.textContent=batteryCharging?'Charging':'Device battery level')};
setInterval(updateBattery,30000);
widgetHTML=function(it){if(it.widget==='android-native')return '<div class="native-widget-host" data-native-id="'+Number(it.nativeId)+'">'+esc(it.nativeName||'Android widget')+'</div>';
 let html=orig.widgetHTML(it);if(it.widget==='battery')html=html.replace('Est. 14 h 20 m','Device battery level');if(it.widget==='info'){html=html.replace('AURA One',esc(deviceData.model||'Android')).replace('128 GB',deviceData.storage?Math.round(deviceData.storage/1e9)+' GB':'Unavailable').replace(/<b>\d+ GB<\/b>(?=<\/div>\s*<div class="row"><span>Build)/, '<b>'+ (deviceData.memory?Math.round(deviceData.memory/1e9)+' GB':'Unavailable')+'</b>')}return html};
widgetTap=function(it){if(it.widget==='android-native'){showResize(it);return}return orig.widgetTap(it)};
WIDGETS.push({id:'android-native',name:'Android widgets',desc:'Installed app widgets',w:1,h:1,glyph:'grid'});
addWidgetToPage=function(id){if(S.settings.lockLayout){toast('Layout is locked');return}if(id==='android-native'){widgetTarget=curPage;closeModal();N.pickDesktopWidget(S.theme==='cyber'?'red':'blue');return}const def=WIDGETS.find(w=>w.id===id);if(!def)return;const width=Math.min(def.w,S.settings.cols),height=Math.min(def.h,S.settings.rows);let p=curPage,spot=findFree(p,width,height);if(!spot){addPage(curPage);p=curPage;spot=findFree(p,width,height)}if(!spot){toast('No free space.');return}S.pages[p].cells[spot.r+','+spot.c]={uid:uid(),kind:'widget',widget:id,w:width,h:height};save();renderAll();setPage(p);toast(def.name+' added')};
function findNative(id){for(const p of S.pages)for(const it of Object.values(p.cells))if(it.widget==='android-native'&&it.nativeId===id)return it;return null}
function nativeLimits(meta){const grid=pagesEl.querySelector('.page[data-page="'+curPage+'"] .grid'),r=grid?.getBoundingClientRect();const cellW=(r?.width||innerWidth)/S.settings.cols,cellH=(r?.height||innerHeight*.65)/S.settings.rows;const span=(px,cell)=>Math.max(1,Math.ceil(px/cell));const w=Math.min(S.settings.cols,meta.targetW||span(meta.width,cellW)),h=Math.min(S.settings.rows,meta.targetH||span(meta.height,cellH));return {w,h,minW:meta.resizeX?Math.min(S.settings.cols,span(meta.minW||meta.width,cellW)):w,minH:meta.resizeY?Math.min(S.settings.rows,span(meta.minH||meta.height,cellH)):h,maxW:meta.resizeX?(meta.maxW?Math.max(w,Math.min(S.settings.cols,Math.floor(meta.maxW/cellW))):S.settings.cols):w,maxH:meta.resizeY?(meta.maxH?Math.max(h,Math.min(S.settings.rows,Math.floor(meta.maxH/cellH))):S.settings.rows):h}}
window.hydraWidgetAdded=meta=>{if(!meta||!Number.isInteger(meta.id)||meta.id<1||findNative(meta.id))return;const l=nativeLimits(meta);let p=Math.min(widgetTarget??curPage,S.pages.length-1),spot=findFree(p,l.w,l.h);if(!spot){S.pages.splice(p+1,0,{id:uid(),name:'Page '+(p+2),cells:{}});p++;spot=findFree(p,l.w,l.h)}if(!spot){toast('Not enough space');return}S.pages[p].cells[spot.r+','+spot.c]={uid:uid(),kind:'widget',widget:'android-native',nativeId:meta.id,nativeName:meta.name,nativeMeta:meta,w:l.w,h:l.h};widgetTarget=null;closeAllOverlays();save();renderAll();setPage(p,false);toast('Widget added')};
widgetName=(id=>{const original=widgetName;return function(w){return w==='android-native'?'Android widget':original(w)}})();
showResize=function(it){if(it.widget!=='android-native')return orig.showResize(it);const l=nativeLimits(it.nativeMeta||{width:1,height:1});orig.showResize(it);const apply=$('#modal [data-m="save"]');const fn=apply.onclick;apply.onclick=()=>{const w=Number($('#rsW').textContent),h=Number($('#rsH').textContent);if(w<l.minW||w>l.maxW||h<l.minH||h>l.maxH){toast('Widget provider does not support this size');return}fn()}};
window.hydraWidgetEdit=id=>{const it=findNative(id);if(!it||S.settings.lockLayout)return;const el=pagesEl.querySelector('[data-uid="'+it.uid+'"]');if(el){const r=el.getBoundingClientRect();const f=findItem(it.uid);if(f)openContext(f,r.left+r.width/2,r.top+r.height/2)}};
function syncWidgets(){clearTimeout(nativeTimer);nativeTimer=setTimeout(()=>{const blocked=drag||pageDrag||editMode||selectionMode||auraOpen||['drawer','settingsLayer','searchLayer','modalLayer','ctxLayer','folderLayer','lockLayer'].some(id=>$('#'+id)?.classList.contains('open'));const items=blocked?[]:[...pagesEl.querySelectorAll('.page[data-page="'+curPage+'"] .native-widget-host')].map(el=>{const r=el.getBoundingClientRect();return {id:Number(el.dataset.nativeId),x:r.left,y:r.top,w:r.width,h:r.height}}).filter(r=>r.x>=0&&r.y>=0&&r.x+r.w<=innerWidth+1&&r.y+r.h<=innerHeight+1);const payload=JSON.stringify({width:innerWidth,editing:false,widgets:items});if(payload!==widgetSig){widgetSig=payload;N.syncDesktopWidgets(payload)}document.querySelectorAll('.native-widget-host').forEach(el=>el.classList.toggle('native-visible',items.some(v=>v.id===Number(el.dataset.nativeId))))},80)}
renderPages=function(){orig.renderPages();syncWidgets()};
renderAll=function(){orig.renderAll();syncWidgets()};
setPage=function(i,animate=true){N.syncDesktopWidgets(JSON.stringify({width:innerWidth,widgets:[]}));widgetSig='';orig.setPage(i,animate);setTimeout(syncWidgets,400)};
for(const id of ['device','drawer','settingsLayer','searchLayer','modalLayer','ctxLayer','folderLayer','lockLayer']){const el=$('#'+id);if(el)new MutationObserver(syncWidgets).observe(el,{attributes:true,attributeFilter:['class']})}
pagesEl.addEventListener('pointerdown',()=>{N.syncDesktopWidgets(JSON.stringify({width:innerWidth,widgets:[]}));widgetSig=''},true);
window.addEventListener('pointerup',()=>setTimeout(syncWidgets,400),true);
window.addEventListener('pointercancel',syncWidgets,true);window.addEventListener('resize',syncWidgets);
window.hydraRefreshWidgets=()=>{widgetSig='';syncWidgets()};
window.hydraWallpaper=(data,selected)=>{if(selected&&safeImage(data)){S.wallpaper.image=data;save();applyWallpaper();openWallpaperPicker();toast('Wallpaper applied')}};
openWallpaperPicker=function(){orig.openWallpaperPicker();const input=$('#wpFile');if(input)input.addEventListener('click',e=>{e.preventDefault();N.pickWallpaper()})};
exportBackup=function(){const copy=JSON.parse(JSON.stringify(S));delete copy.pin;copy.pages.forEach(p=>Object.keys(p.cells).forEach(key=>{if(p.cells[key].widget==='android-native')delete p.cells[key]}));N.exportAuraBackup(JSON.stringify(copy,null,2))};
const panelBackupOriginal=panelBackup;
panelBackup=function(){const out=panelBackupOriginal();const after=out.after;out.after=()=>{after?.();const el=$('#impFile');if(el)el.addEventListener('click',e=>{e.preventDefault();N.importAuraBackup()})};return out};
// Imported data is intentionally restricted to primitive settings and validated app placements; never inject raw imported styles or HTML.
window.auraImportBackup=raw=>{try{const incoming=JSON.parse(raw);if(!incoming||!Array.isArray(incoming.pages))throw Error();const base=defaultState();const next={...S};const groups=['settings','clock','gestures','search','aura'];for(const group of groups){next[group]={...S[group]};for(const [key,def] of Object.entries(base[group])){const v=incoming[group]?.[key];if(typeof v!==typeof def)continue;if(typeof v==='boolean')next[group][key]=v;else if(typeof v==='number'&&Number.isFinite(v)&&v>=0&&v<=150)next[group][key]=v;else if(typeof v==='string'&&/^[a-zA-Z0-9# _,.()…-]{1,60}$/.test(v))next[group][key]=v}}
 next.settings.rows=Math.max(3,Math.min(8,Math.round(next.settings.rows)));next.settings.cols=Math.max(3,Math.min(6,Math.round(next.settings.cols)));
 const itemSafe=it=>{if(!it||typeof it!=='object')return null;const out={uid:uid(),kind:it.kind};if(it.kind==='app'&&(nativeMap.has(it.app)||['settings','aura'].includes(it.app))){out.app=it.app;return out}if(it.kind==='folder'&&Array.isArray(it.apps)){out.name=String(it.name||'Folder').slice(0,60);out.apps=it.apps.filter(id=>nativeMap.has(id)||['settings','aura'].includes(id)).slice(0,100);return out.apps.length?out:null}if(it.kind==='widget'&&WIDGETS.some(w=>w.id===it.widget&&w.id!=='android-native')){out.widget=it.widget;out.w=Math.max(1,Math.min(next.settings.cols,Number(it.w)||1));out.h=Math.max(1,Math.min(next.settings.rows,Number(it.h)||1));return out}return null};
 next.pages=incoming.pages.slice(0,100).map((p,i)=>{const cells={};for(const [key,it] of Object.entries(p.cells||{})){if(!/^[1-8],[1-6]$/.test(key))continue;const safe=itemSafe(it);if(safe)cells[key]=safe}return{id:uid(),name:String(p.name||'Page '+(i+1)).slice(0,60),cells}});if(!next.pages.length)throw Error();next.dock=(Array.isArray(incoming.dock)?incoming.dock:[]).map(itemSafe).filter(it=>it&&it.kind!=='widget').slice(0,8);if(THEMES.some(t=>t.id===incoming.theme))next.theme=incoming.theme;S=next;curPage=0;save();renderAll();closeSettings();toast('Backup imported')}catch(_){toast('Invalid backup file')}};
openVoice=function(context){if(!S.aura.voice){toast('Voice input is disabled in AURA settings');return}voiceContext=context;if(context!=='search'){openAura();setAuraState('listening');setAuraCap('Listening…')}N.listen()};
startListening=function(){openVoice('aura')};
window.hydraVoice=(text,error)=>{if(error||!text){setAuraState('idle');setAuraCap(AURA_CAPTION);toast(error||'No speech received');return}if(voiceContext==='search'){openSearch();$('#searchInput').value=text;renderSearch(text)}else sendAura(text)};
askAura=async function(text){const q=text.toLowerCase();if(/weather/.test(q))return 'Weather widget displays demo data. Live weather is not connected.';if(/battery/.test(q)){readDevice();return 'Battery is at '+batteryLevel+'%'+(batteryCharging?' and charging.':'.')}if(/wi-?fi|bluetooth|focus|do not disturb|dnd|flashlight/.test(q)){const key=/wi-?fi/.test(q)?'wifi':/bluetooth/.test(q)?'bluetooth':/flashlight/.test(q)?'flash':'dnd';toggleQuick(key);return 'Opening Android settings.'}return orig.askAura(text)};
respondAura=async function(text,id){setAuraState('thinking');setAuraCap('Analyzing context…');const reply=await askAura(text);if(id!==auraRun)return;setAuraState('speaking');setAuraCap('AURA is responding');if(S.aura.voice)N.speakAura(reply);await typeAura(addAuraMsg('ai'),reply,id);if(id!==auraRun)return;setAuraState('idle');setAuraCap(AURA_CAPTION)};
window.hydraBack=()=>{if($('#modalLayer').classList.contains('open'))closeModal();else if(auraOpen)closeAura();else if($('#settingsLayer').classList.contains('open'))$('#setBack').click();else if($('#searchLayer').classList.contains('open'))closeSearch();else if($('#drawer').classList.contains('open'))closeDrawer();else if(folderOpen)closeFolder();else if($('#ctxLayer').classList.contains('open'))closeContext();else if(editMode)exitEdit();else if(selectionMode)exitSelection();else if($('#lockLayer').classList.contains('open'))$('#lockLayer').classList.remove('open');else setPage(S.defaultPage||0)};
window.hydraGoHome=()=>{closeAllOverlays();closeSettings();closeAura();$('#lockLayer').classList.remove('open');setPage(S.defaultPage||0,false)};
window.hydraCancelGestures=()=>{widgetSig='';N.syncDesktopWidgets(JSON.stringify({width:innerWidth,widgets:[]}))};
S.settings.badges=false;N.loadApps();updateBattery();syncWidgets();
})();
