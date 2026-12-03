
const { chromium } = require('playwright');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const http = require('node:http');
const html=fs.readFileSync('app/src/main/assets/index.html','utf8');
const now=Date.now();
const icon='data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jR6UAAAAASUVORK5CYII=';
const apps=Array.from({length:62},(_,i)=>({id:'app-'+String(i).padStart(2,'0'),name:'App '+String(i).padStart(2,'0'),icon}));
const history=[{id:'app-00',name:'App 00',time:now-1000},{id:'app-00',name:'App 00',time:now-5000},{id:'app-01',name:'App 01',time:now-86400000}];
const server=http.createServer((req,res)=>{res.writeHead(200,{'Content-Type':'text/html; charset=utf-8'});res.end(html)});
async function visible(page,sel){await page.locator(sel).waitFor({state:'visible'});}
async function anyVisible(page,sel){await page.locator(sel).first().waitFor({state:'visible'});}
async function boxCenter(locator){const b=await locator.boundingBox();assert(b,'Missing bounding box');return {x:b.x+b.width/2,y:b.y+b.height/2}}
async function noGhost(page){assert.equal(await page.locator('.ws-ghost,.drag-over,.ws-dragging').count(),0,'stuck drag state')}
async function main(){
 await new Promise(r=>server.listen(0,'127.0.0.1',r));
 const browser=await chromium.launch({headless:true,args:['--no-sandbox','--disable-dev-shm-usage']});
 try {
 const context=await browser.newContext({viewport:{width:390,height:844},deviceScaleFactor:2,isMobile:true,hasTouch:true,reducedMotion:'no-preference'});
 await context.addInitScript(({apps,history})=>{let recent=history.slice();window.__launches=[];window.__systemAssistantCalls=0;window.__touchTrace=[];for(const type of ['touchstart','touchmove','touchend','touchcancel','pointerdown','pointermove','pointercancel','lostpointercapture'])window.addEventListener(type,e=>{window.__touchTrace.push({type,target:e.target?.id||e.target?.className?.toString(),x:e.clientX??e.changedTouches?.[0]?.clientX,y:e.clientY??e.changedTouches?.[0]?.clientY});if(window.__touchTrace.length>150)window.__touchTrace.shift()},true);window.HydraNative={loadApps:()=>setTimeout(()=>window.hydraApps(apps),10),recent:()=>JSON.stringify(recent),clearRecent:()=>{recent=[];window.hydraRecentCleared()},launchApp:id=>window.__launches.push(id),defaultHome:()=>{},isDefaultHome:()=>true,cancel:()=>{},listen:()=>{},command:()=>{},setTheme:()=>{},appInfo:()=>{},openSystemAssistant:()=>{window.__systemAssistantCalls++},systemAssistantSettings:()=>{}}},{apps,history});
 const page=await context.newPage();const errors=[];page.on('pageerror',e=>errors.push(String(e)));
 const url='http://127.0.0.1:'+server.address().port;await page.goto(url);await anyVisible(page,'#wsGrid .ws-app');
 assert.equal(await page.locator('#wsGrid .ws-app').first().getAttribute('data-app-id'),'app-00');
 assert.equal(await page.locator('select').count(),0);
 // A malformed closing tag once moved hidden settings groups outside the drawer.
 // Validate real parsed DOM ancestry, not merely source IDs or element visibility.
 const layout=await page.evaluate(()=>{
   const app=document.getElementById('app'),drawer=document.getElementById('drawer'),settings=document.getElementById('wsSettingsScroll'),vp=document.getElementById('wsViewport');
   const r=vp.getBoundingClientRect();const buttons=[...document.querySelectorAll('#wsGrid .ws-app')];
   return {groups:[...document.querySelectorAll('.ws-group')].map(el=>({name:el.querySelector('h3')?.textContent,inside:settings.contains(el),hidden:el.getClientRects().length===0})),drawerOwnsSettings:drawer.contains(settings),unexpectedChildren:[...app.children].filter(el=>el.classList.contains('ws-group')).map(el=>el.textContent.slice(0,80)),height:r.height,hitTests:buttons.map(el=>{const b=el.getBoundingClientRect();const x=b.left+b.width/2,y=b.top+b.height/2;const hit=document.elementFromPoint(x,y);return {id:el.dataset.appId,hit:hit?.closest('.ws-app')?.dataset.appId??null,interceptor:hit?.id||hit?.className||hit?.tagName,inside:y>=r.top&&y<=r.bottom}})};
 });
 assert.equal(layout.drawerOwnsSettings,true,JSON.stringify(layout));
 assert.equal(layout.groups.length,10,JSON.stringify(layout));
 assert(layout.groups.every(g=>g.inside&&g.hidden),JSON.stringify(layout));
 assert.deepEqual(layout.unexpectedChildren,[],JSON.stringify(layout));
 assert(layout.height>100,JSON.stringify(layout));
 assert(layout.hitTests.length>0&&layout.hitTests.every(h=>h.id===h.hit&&h.inside),JSON.stringify(layout));
 console.log('PASS: settings DOM containment, hidden panels and every visible app hit target');
 const cdp=await context.newCDPSession(page);
 async function touch(type,x,y){await cdp.send('Input.dispatchTouchEvent',{type,touchPoints:type==='touchEnd'||type==='touchCancel'?[]:[{x,y,id:1}]})}
 async function enterSettings(){if(!(await page.locator('#deskEditBar').isVisible())){const a=await boxCenter(page.locator('#desktopClock'));await touch('touchStart',a.x,a.y);await page.waitForTimeout(450);await touch('touchEnd');await visible(page,'#deskEditBar')}await page.locator('#deskSettings').tap();await visible(page,'#deskSettingsIndex')}
 async function category(id){if(!(await page.locator('#deskSettingsIndex').isVisible()))await page.locator('#drawerClose').tap();await page.locator('#deskSettingsIndex [data-category="'+id+'"]').tap()}
 async function closePanel(){if(await page.locator('#drawer').isVisible()){await page.locator('#drawerClose').tap();await page.waitForTimeout(300);if(await page.locator('#drawer').isVisible())await page.locator('#drawerClose').tap();await page.locator('#drawer').waitFor({state:'hidden'})}if(await page.locator('#deskEditBar').isVisible())await page.locator('#deskDone').tap()}
 async function swipe(){
  const item=page.locator('#wsGrid .ws-app').nth(2);
  await item.waitFor({state:'visible'});await page.waitForTimeout(150);
  const a=await boxCenter(item);
  const initial=await page.evaluate(({x,y})=>({hit:document.elementFromPoint(x,y)?.closest('.ws-app')?.dataset.appId??null,reduced:matchMedia('(prefers-reduced-motion: reduce)').matches,prefs:localStorage.getItem('hydra-workspace-v2'),viewport:[innerWidth,innerHeight]}),a);
  assert.equal(initial.hit,await item.getAttribute('data-app-id'),'Swipe starts on the intended app: '+JSON.stringify(initial));
  await touch('touchStart',a.x,a.y);
  for(let i=1;i<=8;i++){await touch('touchMove',a.x-i*14,a.y);await page.waitForTimeout(15)}
  try{await page.waitForFunction(()=>/^translate3d\(-/.test(document.getElementById('wsGrid').style.transform),null,{timeout:1500})}
  catch(e){const state=await page.evaluate(()=>({trace:window.__touchTrace,transform:document.getElementById('wsGrid').style.transform,preview:!!document.querySelector('.ws-preview'),root:document.documentElement.className}));throw new Error('Finger-following swipe did not animate: '+JSON.stringify({initial,state}),{cause:e})}
  assert.equal(await page.locator('.ws-preview').count(),1,'Adjacent page must be visible during swipe');
  await touch('touchEnd');await page.waitForTimeout(340);
 }
 await swipe();assert.equal(await page.locator('#wsDots [aria-current=true]').getAttribute('aria-label').then(s=>s.split(' ')[2]),'2');
 await page.locator('#wsDots button').first().tap();await page.waitForTimeout(340);
 assert.equal(await page.locator('#wsGrid .ws-app').first().getAttribute('data-app-id'),'app-00');
 const tapPoint=await boxCenter(page.locator('#wsGrid .ws-app').first());await touch('touchStart',tapPoint.x,tapPoint.y);await touch('touchEnd');await page.waitForTimeout(100);assert.deepEqual(await page.evaluate(()=>window.__launches),['app-00'],'App tap should launch once');
 const first=await boxCenter(page.locator('#wsGrid .ws-app').first()),second=await boxCenter(page.locator('#wsGrid .ws-app').nth(1));
 await touch('touchStart',first.x,first.y);await page.waitForTimeout(440);assert.equal(await page.locator('.ws-ghost').count(),1);
 // Refresh the app list while a finger is held; release must always clear the overlay.
 await page.evaluate(()=>window.HydraNative.loadApps());await page.waitForTimeout(30);
 await touch('touchMove',second.x,second.y);await touch('touchEnd');await page.waitForTimeout(100);await noGhost(page);
 assert.equal(await page.locator('#wsGrid .ws-app').first().getAttribute('data-app-id'),'app-01');
 const a=await boxCenter(page.locator('#wsGrid .ws-app').first()),left=await boxCenter(page.locator('#wsLeft'));
 await touch('touchStart',a.x,a.y);await page.waitForTimeout(440);await touch('touchMove',left.x,left.y);await touch('touchEnd');await page.waitForTimeout(100);await noGhost(page);
 assert.match(await page.locator('#wsLeft').getAttribute('aria-label'),/App 01 shortcut/);
 const b=await boxCenter(page.locator('#wsGrid .ws-app').first());await touch('touchStart',b.x,b.y);await page.waitForTimeout(440);await touch('touchCancel');await noGhost(page);
 await enterSettings();await category('appearance');await visible(page,'#wsSettingsScroll');
 await page.locator('#wsColumns [data-value="5"]').tap();await page.locator('#wsIconSize [data-value="38"]').tap();await page.locator('#deskIconShape [data-value="circle"]').tap();assert.equal(await page.locator('html').getAttribute('data-icon-shape'),'circle');await page.locator('#wsSettingsScroll [data-theme="red"]').tap();assert.equal(await page.locator('html').getAttribute('data-theme'),'red');
 await closePanel();await page.reload();await anyVisible(page,'#wsGrid .ws-app');assert.equal(await page.locator('html').getAttribute('data-theme'),'red');assert.match(await page.locator('#wsLeft').getAttribute('aria-label'),/App 01 shortcut/);
 await enterSettings();await category('folders');await page.locator('#deskRecent').tap();await anyVisible(page,'.ws-recent-name');assert.equal(await page.locator('.ws-recent-name').count(),2);assert.equal(await page.locator('.ws-recent-count').first().textContent(),'2×');
 await page.locator('#appSearch').fill('App 01');assert.equal(await page.locator('.ws-recent-name').count(),1);
 await page.locator('#appSearch').fill('');await page.locator('#wsClearRecent').tap();await page.locator('#wsMenuCard button').filter({hasText:'Clear history'}).tap();await visible(page,'.ws-recent-empty');await closePanel();
 await page.locator('#launch').tap();await visible(page,'#sheet');await page.locator('#sheet [data-theme="neural"]').tap();assert.equal(await page.locator('html').getAttribute('data-theme'),'neural');await page.locator('#close').tap();
 await page.waitForTimeout(300);
 // Every transition choice must be selectable, persistent, and move to the next page.
 await enterSettings();await category('transitions');
 await page.locator('#wsSpeed [data-value="fast"]').tap();
 for(const style of ['fade','zoom','depth','cube','stack','flip','carousel','parallax','slide']){
   await page.locator('#wsTransition [data-value="'+style+'"]').tap();
   assert.equal(await page.locator('html').getAttribute('data-ws-transition'),style);
 }
 await page.locator('#wsAssistant [data-value="system"]').tap();
 await closePanel();
 await page.locator('#launch').tap();assert.equal(await page.evaluate(()=>window.__systemAssistantCalls),1);assert.equal(await page.locator('#app').evaluate(el=>el.classList.contains('open')),false);
 // Downward gesture at the top of the drawer should close it, not launch an app.
 await enterSettings();await category('folders');await page.locator('#deskAllApps').tap();await page.waitForTimeout(200);
 await page.waitForFunction(()=>document.getElementById('drawerTitle').textContent==='Your apps.'&&document.getElementById('drawer').getAnimations().length===0);
 const header=await boxCenter(page.locator('.drawer-head span'));const headerHit=await page.evaluate(({x,y})=>{const e=document.elementFromPoint(x,y),d=document.getElementById('drawer'),a=document.getElementById('app'),r=el=>{const b=el.getBoundingClientRect();return {x:b.x,y:b.y,w:b.width,h:b.height,scroll:el.scrollTop,pointer:getComputedStyle(el).pointerEvents}};return {ok:!!e?.closest('.drawer-head'),hit:e?.id||e?.className?.toString()||null,stack:document.elementsFromPoint(x,y).map(el=>el.id||el.className?.toString()).slice(0,10),x,y,head:r(d.querySelector('.drawer-head')),drawer:r(d),app:r(a),viewport:[innerWidth,innerHeight],windowScroll:scrollY}},header);assert(headerHit.ok,'Drawer header must receive gesture: '+JSON.stringify(headerHit));await touch('touchStart',header.x,header.y);
 for(let i=1;i<=7;i++){await touch('touchMove',header.x,header.y+i*16);await page.waitForTimeout(14)}
 await touch('touchEnd');try{await page.locator('#drawer').waitFor({state:'hidden',timeout:3000})}catch(e){throw new Error('Drawer swipe failed '+JSON.stringify(await page.evaluate(()=>({trace:window.__touchTrace.slice(-25),gridScroll:document.getElementById('appGrid').scrollTop,drawer:document.getElementById('drawerTitle').textContent,edit:document.getElementById('app').className}))),{cause:e})}
 assert.equal(await page.locator('#deskEditBar').isVisible(),false);
 await enterSettings();await category('transitions');await page.locator('#wsAssistant [data-value="hydra"]').tap();await page.locator('#wsTransition [data-value="fade"]').tap();await closePanel();
 await page.locator('#wsDots button').nth(1).tap();await page.waitForTimeout(240);assert.match(await page.locator('#wsDots [aria-current=true]').getAttribute('aria-label'),/App page 2 /);
 await page.locator('#wsDots button').first().tap();await page.waitForTimeout(240);await page.reload();await anyVisible(page,'#wsGrid .ws-app');assert.equal(await page.locator('html').getAttribute('data-ws-transition'),'fade');
 await page.locator('#launch').tap();await visible(page,'#sheet');await page.locator('#close').tap();
 await page.waitForTimeout(250);
 for(const size of [{width:390,height:844},{width:360,height:640},{width:320,height:600}]){
  await page.setViewportSize(size);await page.waitForTimeout(120);const bounds=await page.evaluate(()=>{const r=id=>{const b=document.getElementById(id).getBoundingClientRect();return {left:b.left,right:b.right,top:b.top,bottom:b.bottom,center:b.top+b.height/2}};return {prev:r('wsDots'),next:r('wsDots'),dock:r('wsDock'),grid:r('wsViewport'),width:innerWidth,height:innerHeight}});assert(Math.abs(bounds.prev.center-bounds.next.center)<1,'arrows not aligned');assert(bounds.prev.left>=0&&bounds.next.right<=size.width+1,'pagination clipped');assert(bounds.grid.bottom<=bounds.dock.top+1,'apps overlap dock');assert(bounds.dock.bottom<=size.height+1,'dock outside viewport');}
 await noGhost(page);
 assert.equal(await page.locator('#workspaceSettings').isVisible(),false);assert.equal(await page.locator('#wsEdit').isVisible(),false);
 await enterSettings();await category('clock');await page.locator('#deskClockStyle [data-value="analog"]').tap();await page.locator('#deskColorSwatches [data-color="#ff5168"]').tap();await closePanel();assert.equal(await page.locator('#deskClockFace svg').count(),1);
 await page.reload();await anyVisible(page,'#wsGrid .ws-app');assert.equal(await page.locator('#deskClockFace svg').count(),1);
 const cp=await boxCenter(page.locator('#desktopClock'));await touch('touchStart',cp.x,cp.y);await page.waitForTimeout(450);await touch('touchEnd');await visible(page,'#deskEditBar');
 await page.locator('#wsGrid .ws-app').nth(0).tap();await page.locator('#wsGrid .ws-app').nth(1).tap();await page.locator('#deskFolder').tap();await visible(page,'#wsMenuCard .desk-folder-grid');assert.equal(await page.locator('.desk-folder-grid button').count(),2);
 await page.locator('#wsMenuCard button').filter({hasText:'Done'}).tap();await page.locator('#deskDone').tap();await page.reload();await anyVisible(page,'#wsGrid .ws-app');assert.equal(await page.locator('#wsGrid .desk-folder-icon').count(),1);
 // Independent empty page is persisted and does not auto-fill from other pages.
 await page.setViewportSize({width:390,height:844});await page.waitForTimeout(150);
 const p0=await boxCenter(page.locator('#desktopClock'));await touch('touchStart',p0.x,p0.y);await page.waitForTimeout(450);await touch('touchEnd');await visible(page,'#deskEditBar');
 await page.getByRole('button',{name:'Add page',exact:true}).tap();
 assert.equal(await page.locator('#wsGrid .ws-app').count(),0);
 await page.evaluate(()=>window.hydraWidgetAdded({id:123,name:'Test widget',width:180,height:80}));
 await visible(page,'#wsGrid .desktop-widget');
 assert.equal(await page.locator('#wsGrid .ws-app').count(),0);
 await page.locator('#deskDone').tap();await page.reload();await anyVisible(page,'#wsGrid .ws-app');
 await page.locator('#wsDots .ws-dot').nth(1).tap();await page.waitForTimeout(500);
 assert.equal(await page.locator('#wsGrid .desktop-widget').count(),1);
 assert.equal(await page.locator('#wsGrid .ws-app').count(),0);
 const clock=await boxCenter(page.locator('#desktopClock'));await touch('touchStart',clock.x,clock.y);await page.waitForTimeout(450);await touch('touchEnd');await visible(page,'#deskEditBar');
 const widget=page.locator('#wsGrid .desktop-widget');const before=await widget.evaluate(el=>({col:el.style.gridColumn,row:el.style.gridRow}));
 const widgetState=await page.evaluate(()=>({app:document.getElementById('app').className,grid:document.getElementById('wsGrid').className,widget:document.querySelector('#wsGrid .desktop-widget')?.outerHTML,open:document.getElementById('app').classList.contains('open'),drawer:document.getElementById('drawer').hidden}));assert.equal(await page.locator('#wsGrid .widget-move').count(),1,'Edit controls must render: '+JSON.stringify(widgetState));const moveHandle=await boxCenter(page.getByRole('button',{name:'Move Test widget',exact:true}));const step=await page.locator('#wsGrid').evaluate(el=>parseFloat(getComputedStyle(el).gridTemplateRows)+parseFloat(getComputedStyle(el).rowGap));
 await touch('touchStart',moveHandle.x,moveHandle.y);for(let i=1;i<=6;i++){await touch('touchMove',moveHandle.x,moveHandle.y+step*i/6);await page.waitForTimeout(12)}await touch('touchEnd');
 assert.notEqual(await widget.evaluate(el=>el.style.gridRow),before.row,'Widget moves into another cell');
 const resize=await boxCenter(page.getByRole('button',{name:'Resize Test widget',exact:true}));const beforeSize=await widget.evaluate(el=>el.style.gridRow);
 await page.mouse.move(resize.x,resize.y);await page.mouse.down();await page.mouse.move(resize.x,resize.y+step,{steps:6});await page.mouse.up();
 assert.notEqual(await widget.evaluate(el=>el.style.gridRow),beforeSize,'Widget resizes by one row');
 const after=await widget.evaluate(el=>({col:el.style.gridColumn,row:el.style.gridRow}));await page.locator('#deskDone').tap();await page.reload();await anyVisible(page,'#wsGrid .ws-app');await page.locator('#wsDots .ws-dot').nth(1).tap();await page.waitForTimeout(500);assert.deepEqual(await widget.evaluate(el=>({col:el.style.gridColumn,row:el.style.gridRow})),after);
 assert.deepEqual(errors,[]);console.log('PASS: touch swipe, drag refresh, reorder, pin, touch cancellation, custom settings, persistence, recent dedupe/search/clear, assistant, and responsive bounds');
 await context.close();
 }finally{await browser.close();server.close()}
}
main().catch(e=>{console.error(e);server.close();process.exitCode=1});
