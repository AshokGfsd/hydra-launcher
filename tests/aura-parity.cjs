const {chromium}=require('playwright');const assert=require('node:assert/strict');const fs=require('node:fs');const path=require('node:path');
(async()=>{const browser=await chromium.launch({headless:true});try{
const page=await browser.newPage({viewport:{width:390,height:844},isMobile:true,hasTouch:true});const errors=[];page.on('pageerror',e=>errors.push(e.message));await page.goto('file://'+path.resolve('app/src/main/assets/index.html'));await page.waitForFunction(()=>document.querySelectorAll('.page').length>=2);
assert.equal(await page.title(),'AURA Launcher');assert.equal(await page.evaluate(()=>THEMES.length),9);assert.equal(await page.evaluate(()=>Object.keys(WALLPAPERS).length),8);assert.equal(await page.evaluate(()=>WIDGETS.length),8);
await page.evaluate(()=>{window.calls=[];window.HydraNative={deviceState:()=>JSON.stringify({battery:65,charging:false,model:'Test Android',memory:8e9,storage:128e9}),loadApps:()=>{},launchApp:id=>calls.push(['launch',id]),uninstallApp:id=>calls.push(['uninstall',id]),appInfo:id=>calls.push(['info',id]),syncDesktopWidgets:()=>{},openQuickSetting:id=>calls.push(['setting',id]),listen:()=>calls.push(['listen']),pickDesktopWidget:()=>{},pickWallpaper:()=>{},exportAuraBackup:()=>{},importAuraBackup:()=>{},speakAura:()=>{}}});
await page.addScriptTag({content:fs.readFileSync('app/src/main/assets/aura-android.js','utf8')});
await page.evaluate(()=>hydraApps([{id:'com.example/.Main',name:'Example',icon:''},{id:'com.android.chrome/.Main',name:'Chrome',icon:''}]));
assert.equal(await page.evaluate(()=>APPS.some(a=>a.id==='com.example/.Main')),true);
assert.equal(await page.evaluate(()=>APPS.some(a=>a.id==='phone')),false);
await page.evaluate(()=>launchApp('com.example/.Main'));assert.deepEqual(await page.evaluate(()=>calls.at(-1)),['launch','com.example/.Main']);
await page.evaluate(()=>{openSettings('appearance')});assert.equal(await page.locator('#settingsLayer').evaluate(e=>e.classList.contains('open')),true);
await page.evaluate(()=>{closeSettings();addPage(curPage);setPage(S.pages.length-1,false);hydraWidgetAdded({id:123,name:'Test Widget',width:100,height:50,resizeX:true,resizeY:true})});
assert.equal(await page.evaluate(()=>!!S.pages.flatMap(p=>Object.values(p.cells)).find(it=>it.nativeId===123)),true);
await page.evaluate(()=>toggleQuick('wifi'));assert.deepEqual(await page.evaluate(()=>calls.at(-1)),['setting','wifi']);
await page.evaluate(()=>openVoice('search'));assert.deepEqual(await page.evaluate(()=>calls.at(-1)),['listen']);
await page.evaluate(()=>{closeAllOverlays();closeSettings();for(const theme of THEMES){applyThemeById(theme.id);if(S.theme!==theme.id)throw Error('Theme failure '+theme.id)}applyThemeById('midnight');for(const transition of ['slide','fade','depth','cube','stack','zoom','parallax','card','none']){S.settings.transition=transition;setPage(0,false);setPage(1,false)}});
for(const panel of ['main','appearance','gestures','others','dock','clock','hidden','widgets','themes','search','backup','aura','privacy','about']){await page.evaluate(p=>openSettings(p),panel);assert((await page.locator('#setTitle').textContent()).length>0,'Panel '+panel);assert((await page.locator('#setBody').textContent()).length>0,'Panel content '+panel)}
await page.evaluate(()=>{closeSettings();hydraGoHome()});assert.deepEqual(errors,[]);console.log('PASS: exact AURA reference boot, theme and widget catalogs, native app mapping, app launch, settings, native widget placement, voice bridge and quick settings');
}finally{await browser.close()}})().catch(e=>{console.error(e);process.exitCode=1});
