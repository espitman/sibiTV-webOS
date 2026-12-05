'use strict';
const native=!!window.SibiNative,root=document.querySelector('#app'),modal=document.querySelector('#modal');
let state={titles:[],settings:{},server:{devices:[],requests:[]},workflow:{}},route={view:'library',tab:'Movies'},historyStack=[],serial=0,pending=new Map(),selectedFiles=new Set(),flowPoll=null,working=false,toastTimer,seasonCache=new Map(),seasonLoading=new Set(),code=null,secrets=null,reveal=false,filter='all',sort='manual',search='',fileFilter='all';
let selectionScanId=null,flowEpoch=0;
let tmdbSearch={query:'',type:'ALL',page:0,totalPages:0,results:[],loading:false,error:''},tmdbEpoch=0;
const reviewIdentity=w=>w.scanId||JSON.stringify([w.folderUri,(w.files||[]).map(f=>f.uri||f.name)]);
function clearScanSelection(){selectedFiles=new Set();selectionScanId=null;delete route.reviewFiles;delete route.reviewScanId;clearTimeout(flowPoll);flowEpoch++;}
try{
 const resumeRoute=!native||sessionStorage.getItem('sibitv-admin-started')==='1';
 if(resumeRoute){
  const saved=JSON.parse(localStorage.getItem('sibitv-route')||'null');
  if(saved&&typeof saved.view==='string'&&['Movies','Series','TMDB','Server','Settings'].includes(saved.tab))route=saved;
  if(route.view==='tmdb-preview')route={view:'tmdb',tab:'TMDB'};
 }
 if(native)sessionStorage.setItem('sibitv-admin-started','1');
}catch{}
const esc=v=>String(v??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const ic=n=>`<i data-lucide="${n}" aria-hidden="true"></i>`;
const act=(action,attrs='')=>`data-action="${action}" ${attrs}`;
const attr=(k,v)=>`data-${k}="${esc(v)}"`;
const video=f=>f.mime?.startsWith('video/')||/\.(mkv|mp4|m4v|avi|mov|ts|m2ts|webm)$/i.test(f.filename||f.name||'');
const quantity=(n,word)=>n+' '+word+(n===1?'':'s');
const bytes=n=>n<0?'Unknown size':n>=1073741824?(n/1073741824).toFixed(1)+' GB':n>=1048576?(n/1048576).toFixed(1)+' MB':Math.max(1,Math.round(n/1024))+' KB';
const language=c=>({en:'English',fa:'Persian',fr:'French',de:'German',es:'Spanish',ko:'Korean',ja:'Japanese',zh:'Chinese',it:'Italian',ar:'Arabic',tr:'Turkish',hi:'Hindi'}[c]||c||'Unknown');
const summary=(text,limit)=>text&&text.length>limit?esc(text.slice(0,limit).replace(/\s+\S*$/,''))+'… <button class="link" data-action="read-overview">Read more</button>':esc(text||'No overview available.');
const fmtDate=d=>(d||'').slice(0,4)||'Year unknown';
const ago=t=>!t?'Not connected yet':Date.now()-t<120000?'Connected':Date.now()-t<3600000?'Last seen '+Math.max(1,Math.round((Date.now()-t)/60000))+' min ago':'Offline';
const titleById=id=>state.titles.find(t=>t.id===id),currentTitle=()=>titleById(route.id),currentFile=()=>state.titles.flatMap(t=>t.files||[]).find(f=>f.id===route.fileId);
function poster(t){const urls=[];if(/^\/images\/(movie|series)-[0-9]+-poster\.jpg$/.test(t.posterUrl||''))urls.push(t.posterUrl);if(/^\/[a-zA-Z0-9._-]+$/.test(t.posterPath||'')){const direct='https://image.tmdb.org/t/p/w342'+t.posterPath,proxy='https://sibitv-tmdb-gateway.sibitv-tmdb-gateway.workers.dev/t/p/w342'+t.posterPath;const mode=state.settings.tmdbMode||'auto';if(mode==='proxy')urls.push(proxy);else{urls.push(direct);if(mode==='auto')urls.push(proxy);}}const src=urls.shift();return `<div class="poster">${src?`<img loading="lazy" src="${esc(src)}" alt="${esc(t.title)} poster" data-fallbacks="${esc(JSON.stringify(urls))}">`:`${ic('film')}`}</div>`}
function button(label,action,icon='arrow-right',secondary=false,attrs=''){return `<button type="button" class="btn ${secondary?'secondary':''}" ${act(action,attrs)} ${working?'disabled':''}>${esc(label)}${icon?ic(icon):''}</button>`}
function iconbutton(icon,action,label,attrs='',classes=''){return `<button type="button" class="iconbtn ${classes}" aria-label="${esc(label)}" ${act(action,attrs)}>${ic(icon)}</button>`}
function topbar(title,menu=false){return `<header class="top">${iconbutton('arrow-left','back','Back')}<b>${esc(title)}</b>${menu?iconbutton('ellipsis','title-menu','More title actions'): '<span></span>'}</header>`}
function brand(){const online=state.server.running;return `<div class="brandrow"><div class="brand">Sibi<span class="gold">TV</span></div><span class="online"><i class="dot" style="background:${online?'#49c58f':'#777780'}"></i><span id="server-status">${online?'Server online':'Server offline'}</span></span></div>`}
function nav(active){return `<nav class="nav" aria-label="Main navigation">${[['Movies','film'],['Series','layers-2'],['TMDB','search'],['Server','server'],['Settings','settings-2']].map(([label,icon])=>`<button type="button" class="${active===label?'active':''}" aria-label="${label==='TMDB'?'TMDB Search':label}" ${act('tab',attr('tab',label))} ${active===label?'aria-current="page"':''}>${ic(icon)}<span>${label}</span></button>`).join('')}</nav>`}
function screen(html,footer=nav(route.tab||'Movies')){return `<section class="content">${html}</section>${footer}`}
function bottom(label,action,icon='arrow-right',disabled=false){return `<div class="bottomaction">${button(label,action,icon,false,disabled?'disabled':'')}</div>`}
function tabs(items,selected,action){return `<div class="tabs scrollchips">${items.map(([key,label])=>`<button class="${selected===key?'selected':''}" ${act(action,attr('value',key))} aria-pressed="${selected===key}">${label}</button>`).join('')}</div>`}
function kv(a,b){return `<div class="kv"><span>${esc(a)}</span><span>${esc(b)}</span></div>`}
function alertBox(text,icon='info'){return `<div class="alert">${ic(icon)}<span>${esc(text)}</span></div>`}
function emptyBlock(title,text){return `<div class="empty-mini"><h3>${esc(title)}</h3><p>${esc(text)}</p></div>`}
function hero(t){return `<div class="smallhero"><div class="mini">${poster(t)}</div><div><div class="eyebrow">${t.type==='SERIES'?'TV SERIES':'MOVIE'}</div><h1>${esc(t.title)}</h1><div class="rating">★ ${Number(t.rating||0).toFixed(1)} <span class="muted">/ 10 · TMDB</span></div><div class="tags"><span class="tag">${esc(fmtDate(t.releaseDate))}</span><span class="tag">${t.type==='SERIES'?(t.seasons||[]).filter(s=>s.season_number>0).length+' seasons':(t.runtime?t.runtime+' min':'Runtime unknown')}</span>${(t.genres||[]).slice(0,1).map(g=>`<span class="tag">${esc(g.name)}</span>`).join('')}</div></div></div>`}
function step(n,title,desc){return `${topbar('Add to library')}<div class="step"><div class="eyebrow">STEP ${n} OF 4</div><h1>${esc(title)}</h1><p style="margin-top:10px">${esc(desc)}</p><div class="stepdots">${[1,2,3,4].map(i=>`<i class="${i<=n?'on':''}"></i>`).join('')}</div></div>`}
function field(label,id,value,type='text',extra=''){return `<label class="label" for="${id}">${esc(label)}</label><input class="input" id="${id}" type="${type}" value="${esc(value)}" ${extra}>`}
function setting(icon,title,desc,key){return `<label class="setting">${ic(icon)}<span class="grow"><h3 style="font-size:13px">${esc(title)}</h3><span class="sub">${esc(desc)}</span></span><input type="checkbox" data-setting="${key}" aria-label="${esc(title)}" ${state.settings[key]?'checked':''}></label>`}
function settingLink(icon,title,desc,action){return `<button class="setting setting-action" ${act(action)}>${ic(icon)}<span class="grow"><h3>${esc(title)}</h3><span class="sub">${esc(desc)}</span></span>${ic('chevron-right')}</button>`}
async function api(path,body,method){method=method|| (body?'POST':'GET');if(native){return new Promise((resolve,reject)=>{const id='r'+(++serial);const timer=setTimeout(()=>{pending.delete(id);reject(Error('The operation took too long. Please try again.'));},65000);pending.set(id,{resolve,reject,timer});window.SibiNative.request(id,JSON.stringify({path,method,body:body||{}}));});}
const response=await fetch(path,{method,headers:{'Content-Type':'application/json'},...(body?{body:JSON.stringify(body)}:{})});let data;try{data=await response.json()}catch{throw Error('The phone server is unavailable. Start sharing on the phone.')}if(!response.ok){if(response.status===401){route={view:'login'};render()}throw Error(data.error||'Request failed');}return data;}
window.nativeResult=(id,response)=>{const p=pending.get(id);if(!p)return;clearTimeout(p.timer);pending.delete(id);if(response.ok)p.resolve(response.data);else p.reject(Error(response.error||'Operation failed'));};
window.showToast=function(text){const t=document.querySelector('#toast');t.textContent=text;t.classList.remove('hidden');clearTimeout(toastTimer);toastTimer=setTimeout(()=>t.classList.add('hidden'),4500)};
const libraryBackViews=new WeakMap();
function go(view,args={},replace=false){
 if(!replace){
  const previous={...route};
  historyStack.push(previous);
  if(route.view==='library'&&view==='details'){
   const scrollTop=root.querySelector('.content')?.scrollTop||0;
   const content=document.createDocumentFragment();
   content.append(...root.childNodes);
   libraryBackViews.set(previous,{content,scrollTop,titles:state.titles});
  }
 }
 route={view,tab:route.tab||'Movies',...args};
 secrets=null;reveal=false;render();
 if(view==='connect')loadCode();
 if(view==='episodes'||view==='match')ensureSeason();
}
function restoreBackView(){
 const libraryView=libraryBackViews.get(route);
 const restored=libraryView&&libraryView.titles===state.titles;
 if(restored){
  root.replaceChildren(libraryView.content);
  renderedView=route.view;
  saveRoute();
  updateServerIndicator();
 }else render();
 const content=root.querySelector('.content');
 const scrollTop=libraryView?.scrollTop??(route.view==='tmdb'?route.resultsScrollTop:undefined);
 if(content&&Number.isFinite(scrollTop))content.scrollTop=scrollTop;
 if(restored)animateDetails(content,false,true);
 libraryBackViews.delete(route);
}
window.appBack=()=>{if(route.reordering){void transitionGridControls(false);return;}if(root.querySelector('.title-order-menu')){closeTitleOrderMenu();return;}if(modal.open){modal.close();return}if(state.workflow.busy&&['loading','scanning','importing'].includes(route.view)){showConfirm('Cancel this operation?','The original files will be kept.','cancel-work','Cancel operation');return}if(historyStack.length){route=historyStack.pop();restoreBackView();}else if(route.view!=='library'){route={view:'library',tab:route.tab||'Movies'};render()}else if(native)api('/native/close').catch(()=>{});};
function syncFlow(force=false){const w=state.workflow||{};if(force||['loading','preview','folder','scanning','review','importing','success','workflowError'].includes(route.view)){route={...route,view:w.stage==='error'?'workflowError':w.stage||'add'};if(w.stage==='review'&&selectionScanId!==reviewIdentity(w)){selectedFiles=new Set((w.files||[]).map((f,i)=>i));selectionScanId=reviewIdentity(w);}render();}clearTimeout(flowPoll);if(w.busy)flowPoll=setTimeout(pollFlow,650);}
async function pollFlow(){const epoch=flowEpoch;try{const next=await api('/api/admin/workflow');if(epoch!==flowEpoch)return;state.workflow=next;if(state.workflow.stage==='success')await refresh(false);syncFlow();}catch(e){showToast(e.message)}}
async function refresh(draw=true){state=await api('/api/admin/state');if(draw)render();return state}
window.serverTick=async()=>{if(working||state.workflow.busy||['login','add','edit','match'].includes(route.view)||modal.open)return;try{const latest=await api('/api/admin/status');state.server=latest.server;state.settings=latest.settings;if(['server','connect','security'].includes(route.view)){if(!root.querySelector('.content')?.getAnimations({subtree:true}).some(animation=>animation.playState==='running'))render(true);}else updateServerIndicator();}catch{}};
function updateServerIndicator(){const label=document.querySelector('#server-status');if(label){label.textContent=state.server.running?'Server online':'Server offline';label.previousElementSibling.style.background=state.server.running?'#49c58f':'#777780';}}
async function scanSelectedFolder(){
 clearScanSelection();
 state.workflow=await api('/api/admin/scan',{});
 syncFlow(true);
}
async function finishFolderSelection(workflow){
 state.workflow=workflow;
 go('folder',{},true);
 if(!workflow.editingId)await scanSelectedFolder();
}
window.folderSelected=()=>withWorking(async()=>{
 await finishFolderSelection(await api('/api/admin/workflow'));
});
window.folderCancelled=()=>showToast('Folder selection cancelled.');
function tmdbView(){const q=route.tmdbQuery??tmdbSearch.query,type=route.tmdbType||tmdbSearch.type;
const controls=`<form id="tmdb-search-form" class="tmdb-controls"><div class="search">${ic('search')}<input id="tmdb-query" type="search" placeholder="Movie or series title" aria-label="TMDB title" maxlength="200" autocomplete="off" enterkeyhint="search" value="${esc(q)}"></div><button class="btn" type="submit" ${tmdbSearch.loading?'disabled':''}>${ic(tmdbSearch.loading?'loader-circle':'search')}${tmdbSearch.loading?'Searching…':'Search'}</button></form>`;
let body;if(tmdbSearch.loading&&!tmdbSearch.results.length)body=`<div class="spincenter" role="status">${ic('loader-circle')}<p>Searching TMDB…</p></div>`;
else if(tmdbSearch.error)body=`<div class="panel quiet" role="alert"><h3>Search unavailable</h3><p>${esc(tmdbSearch.error)}</p><div class="topmargin">${button('Try again','tmdb-search','rotate-cw',true)}</div></div>`;
else if(!tmdbSearch.page)body=`<div class="center tmdb-empty"><div class="bigicon">${ic('search')}</div><h2>Find your next title</h2><p>Search by name, choose the correct movie or series, then add it to your library. A folder is optional.</p></div>`;
else body=`<div class="search-result-title" aria-live="polite">${quantity(tmdbSearch.results.length,'title')} shown for “${esc(tmdbSearch.query)}”</div><table class="tmdb-table" aria-label="TMDB search results"><thead><tr><th scope="col">Title</th><th scope="col">Year</th><th scope="col">Type</th><th scope="col"><span class="visually-hidden">Select</span></th></tr></thead><tbody>${tmdbSearch.results.map(t=>{const existing=state.titles.find(item=>Number(item.tmdbId)===t.tmdbId&&item.type===t.type);return `<tr class="tmdb-row"><td><div class="tmdb-title-cell">${poster(t)}<div><div class="tmdb-row-title" dir="auto">${esc(t.title)}</div>${existing?'<div class="tmdb-existing">In your library</div>':''}</div></div></td><td class="tmdb-year">${esc((t.releaseDate||'').slice(0,4)||'—')}</td><td class="tmdb-type">${t.type==='SERIES'?'Series':'Movie'}</td><td class="tmdb-select-cell"><button type="button" class="tmdb-result tmdb-row-select" aria-label="Preview ${esc(t.title)} ${(t.releaseDate||'').slice(0,4)} ${t.type==='SERIES'?'Series':'Movie'}" ${act('tmdb-preview',attr('id',t.tmdbId)+' '+attr('type',t.type))}>${ic('chevron-right')}</button></td></tr>`}).join('')}</tbody></table>${!tmdbSearch.results.length?emptyBlock('No titles found','Try another title or choose a different content type.'):''}${tmdbSearch.page<tmdbSearch.totalPages?`<div class="topmargin">${button(tmdbSearch.loading?'Loading…':'Load more','tmdb-more','chevron-down',true,tmdbSearch.loading?'disabled':'')}</div>`:''}`;
return screen(`${brand()}<div class="heading"><div><h1>TMDB Search</h1><p>Find movies and series by title.</p></div></div>${controls}${tabs([['ALL','All titles'],['MOVIE','Movies'],['SERIES','Series']],type,'tmdb-filter')}${body}`,nav('TMDB'));
}
function previewImage(path,size,alt){
 if(!/^\/[a-zA-Z0-9._-]+\.(jpg|jpeg|png|webp)$/i.test(path||''))return '';
 return `<img src="https://image.tmdb.org/t/p/${size}${esc(path)}" alt="${esc(alt)}" loading="lazy" decoding="async">`;
}
function creditPhoto(person){
 const initials=(person.name||'').trim().split(/\s+/).slice(0,2).map(word=>word[0]).join('');
 const path=person.profile_path;
 const image=/^\/[a-zA-Z0-9._-]+\.(jpg|jpeg|png|webp)$/i.test(path||'')
  ? `<img data-credit-path="${esc(path)}" src="https://image.tmdb.org/t/p/w185${esc(path)}" alt="" loading="lazy" decoding="async">` : '';
 return `<div class="credit-photo" aria-hidden="true"><span>${esc(initials)}</span>${image}</div>`;
}
document.addEventListener('load',event=>{
 const photo=event.target;
 if(photo.matches?.('img[data-credit-path]')&&!matchMedia('(prefers-reduced-motion: reduce)').matches){
  photo.animate([{opacity:0},{opacity:1}],{duration:350,easing:'ease-out'});
 }
},true);
document.addEventListener('error',event=>{
 const photo=event.target;
 if(!photo.matches?.('img[data-credit-path]'))return;
 if(photo.dataset.creditRetry){photo.hidden=true;return;}
 photo.dataset.creditRetry='1';
 photo.src='https://sibitv-tmdb-gateway.sibitv-tmdb-gateway.workers.dev/t/p/w185'+photo.dataset.creditPath;
},true);
let tmdbPreview=null;
async function showTmdbPreview(id,type){
 const result=tmdbSearch.results.find(item=>item.tmdbId===id&&item.type===type);
 if(!result)return;
 const request={result};
 tmdbPreview=request;
 if(route.view==='tmdb-preview')render();
 else {
  if(route.view==='tmdb')route.resultsScrollTop=root.querySelector('.content')?.scrollTop||0;
  go('tmdb-preview',{id,type});
 }
 try{
  request.data=await api('/api/admin/tmdb/preview',{tmdbId:id,type});
 }catch(error){
  request.error=error.message;
 }
 if(tmdbPreview===request&&route.view==='tmdb-preview')render();
}
function cinemaHeader(title,{poster='',backdrop='',meta=[],menu=false}={}){
 return `<div class="cinema-heading"><div class="cinema-brand">${brand()}</div>
 <div class="cinema-hero">
 ${backdrop?`<img class="cinema-backdrop cinema-header-image" src="${esc(backdrop)}" alt="">`:''}
 <div class="cinema-toolbar">${iconbutton('arrow-left','back','Back')}<span></span>${menu?iconbutton('ellipsis','title-menu','More title actions'):''}</div>
 <div class="cinema-identity"><span class="cinema-poster-slot" aria-hidden="true">${ic('film')}${poster?`<img class="cinema-poster cinema-header-image" src="${esc(poster)}" alt="">`:''}</span><div><h1 dir="auto">${esc(title)}</h1><div class="cinema-meta">${meta.filter(Boolean).map(value=>`<span>${esc(value)}</span>`).join('')}</div></div></div>
 </div></div>`;
}
function minutesLabel(minutes){
 if(!minutes)return '';
 const hours=Math.floor(minutes/60),rest=minutes%60;
 return [hours?hours+'h':'',rest?rest+'m':''].filter(Boolean).join(' ');
}
function detailGallery(items){
 const images=[...new Map(items.filter(item=>item.src).map(item=>[item.src,item])).values()];
 const filter=route.imageFilter||'All';
 const visible=images.filter(item=>filter==='All'||item.label===filter);
 const filters=tabs([['All','All'],['Poster','Posters'],['Backdrop','Backdrops'],['Logo','Logos']],filter,'detail-image-filter');
 const featured=visible.find(item=>item.label==='Backdrop');
 const ordered=featured?[featured,...visible.filter(item=>item!==featured)]:visible;
 return filters+(ordered.length?`<div class="detail-gallery">${ordered.map(item=>{
  const shape=item.label==='Backdrop'?(item===featured?' backdrop featured':' backdrop'):item.label==='Poster'?' portrait':item.label==='Logo'?' logo':'';
  return `<button type="button" class="detail-gallery-photo${shape}" aria-label="Enlarge ${esc(item.label)}" ${act('gallery-open',attr('src',item.src))}><img loading="lazy" src="${esc(item.src)}" alt="${esc(item.label)}"></button>`;
 }).join('')}</div>`:emptyBlock('No images available',''));
}
let galleryImages=[],galleryIndex=0,galleryDrag=null,galleryAnimation=null;
function renderGallery(){
 showModal(`<div class="detail-lightbox">${button('Close','close-modal','x',true)}
  <div class="gallery-viewport"><div class="gallery-track">${[-1,0,1].map(step=>{
   const photo=galleryImages[(galleryIndex+step+galleryImages.length)%galleryImages.length];
   return `<img draggable="false" src="${esc(photo.src)}" alt="${esc(photo.label)}" ${step?'aria-hidden="true"':''}>`;
  }).join('')}</div></div></div>`);
}
function moveGallery(step,offset=0){
 const track=modal.querySelector('.gallery-track');
 if(!track||galleryAnimation)return;
 const position=step===0?0:-step*track.clientWidth;
 const animation=track.animate(
  [{transform:`translateX(${offset}px)`},{transform:`translateX(${position}px)`}],
  {duration:matchMedia('(prefers-reduced-motion: reduce)').matches?0:240,easing:'ease-out',fill:'forwards'}
 );
 galleryAnimation=animation;
 animation.onfinish=()=>{
  galleryAnimation=null;
  track.style.transform='';
  if(step){
   const count=galleryImages.length;
   galleryIndex=(galleryIndex+step+count)%count;
   if(step>0)track.append(track.firstElementChild);
   else track.prepend(track.lastElementChild);
   [...track.children].forEach((image,index)=>{
    const photo=galleryImages[(galleryIndex+index-1+count)%count];
    if(image.getAttribute('src')!==photo.src)image.src=photo.src;
    image.alt=photo.label;
    image.setAttribute('aria-hidden',String(index!==1));
   });
  }
  animation.cancel();
 };
}
modal.addEventListener('close',()=>{
 galleryAnimation?.cancel();
 galleryAnimation=null;
 galleryDrag=null;
});
modal.addEventListener('pointerdown',event=>{
 const viewport=event.target.closest('.gallery-viewport');
 if(!viewport||!event.isPrimary||event.button!==0||galleryImages.length<2||galleryAnimation)return;
 viewport.setPointerCapture(event.pointerId);
 galleryDrag={id:event.pointerId,start:event.clientX,offset:0,viewport};
});
modal.addEventListener('pointermove',event=>{
 if(galleryDrag?.id!==event.pointerId)return;
 const {viewport,start}=galleryDrag;
 const width=viewport.clientWidth;
 galleryDrag.offset=Math.max(-width,Math.min(width,event.clientX-start));
 viewport.firstElementChild.style.transform=`translateX(${galleryDrag.offset}px)`;
});
function endGalleryDrag(event){
 if(galleryDrag?.id!==event.pointerId)return;
 const {viewport,offset}=galleryDrag;
 galleryDrag=null;
 const step=event.type==='pointerup'&&Math.abs(offset)>Math.min(72,viewport.clientWidth*.2)
  ? Math.sign(-offset):0;
 moveGallery(step,offset);
}
modal.addEventListener('pointerup',endGalleryDrag);
modal.addEventListener('lostpointercapture',endGalleryDrag);
document.addEventListener('keydown',event=>{
 if(!modal.open||!modal.querySelector('.detail-lightbox')||galleryImages.length<2||galleryDrag)return;
 if(event.key==='ArrowLeft'||event.key==='ArrowRight'){
  event.preventDefault();
  moveGallery(event.key==='ArrowLeft'?-1:1);
 }
});
const detailImage=(path,label)=>({src:/^\/[a-zA-Z0-9._-]+\.(jpg|jpeg|png|webp|svg)$/i.test(path||'')?'https://image.tmdb.org/t/p/'+(label==='Logo'?'original':'w780')+path:'',label});
const libraryArtwork=new Map();
function tmdbArtwork(data){
 return ['posters','backdrops','logos'].flatMap(group=>
  (data.images?.[group]||[]).map(item=>detailImage(item.file_path,{posters:'Poster',backdrops:'Backdrop',logos:'Logo'}[group]))
 );
}
async function loadLibraryArtwork(){
 const title=currentTitle();
 if(!title||libraryArtwork.has(title.id))return;
 const entry={};
 libraryArtwork.set(title.id,entry);
 try{
  const data=await api('/api/admin/tmdb/preview',{tmdbId:Number(title.tmdbId),type:title.type});
  entry.images=tmdbArtwork(data);
 }catch(error){entry.error=error.message;}
 if(route.view==='details'&&route.id===title.id&&route.section==='images')updateDetailPanel();
}
function updateDetailPanel(){
 const content=root.querySelector('.content');
 const panel=content?.querySelector('.detail-tab-panel');
 if(!panel)return;
 const template=document.createElement('template');
 template.innerHTML=route.view==='details'?detailsView():tmdbPreviewView();
 const nextPanel=template.content.querySelector('.detail-tab-panel');
 if(!nextPanel)return;
 panel.replaceChildren(...nextPanel.childNodes);
 panel.classList.remove('detail-tab-reveal');
 void panel.offsetWidth;
 if(!matchMedia('(prefers-reduced-motion: reduce)').matches)panel.classList.add('detail-tab-reveal');
 icons();
 animateDetails(content,false);
}
function selectDetailTab(section){
 route.section=section;
 try{localStorage.setItem('sibitv-route',JSON.stringify(route));}catch{}
 root.querySelectorAll('[data-action="detail-tab"]').forEach(tab=>{
  const selected=tab.dataset.value===section;
  tab.classList.toggle('selected',selected);
  tab.setAttribute('aria-pressed',String(selected));
 });
 updateDetailPanel();
}
function tmdbPreviewView(){
 const {result,data,error}=tmdbPreview||{};
 if(!result)return tmdbView();
 const {tmdbId:id,type}=result;
 const header=topbar('TMDB Details');
 if(error)return screen(header+`<p role="alert">${esc(error)}</p>`+button('Try again','tmdb-preview','rotate-cw',false,attr('id',id)+' '+attr('type',type)));
 const title=`<h1 dir="auto">${esc(result.title)}</h1>`;
 if(!data)return screen(header+`<div class="tmdb-preview" aria-busy="true">
  ${title}<span class="visually-hidden" role="status">Loading TMDB details…</span>
  <div class="tmdb-preview-skeleton" aria-hidden="true">
   <div class="tmdb-preview-art tmdb-shimmer"></div>
   <div class="tmdb-skeleton-summary">
    <span class="tmdb-shimmer"></span><span class="tmdb-shimmer"></span><span class="tmdb-shimmer"></span>
   </div>
   <div class="tmdb-skeleton-facts">
    ${Array.from({length:6},()=>'<div><span class="tmdb-shimmer"></span><span class="tmdb-shimmer"></span></div>').join('')}
   </div>
   <div class="tmdb-skeleton-people">
    ${Array.from({length:4},()=>'<span class="tmdb-shimmer"></span>').join('')}
   </div>
  </div>
 </div>`);
  const existing=state.titles.find(item=>Number(item.tmdbId)===id&&item.type===type);
  const movie=type==='MOVIE',date=movie?data.release_date:data.first_air_date;
  const facts=[
   ['Release date',date],['Genres',data.genres?.map(g=>g.name).join(', ')],
   ['Rating',data.vote_count?`${Number(data.vote_average).toFixed(1)} / 10 · ${data.vote_count} votes`:''],
   ['Runtime',(movie?data.runtime:data.episode_run_time?.[0])||0],
   ['Original language',data.spoken_languages?.find(lang=>lang.iso_639_1===data.original_language)?.english_name||data.original_language],
   ['Status',data.status],['Seasons',movie?'':data.number_of_seasons],['Episodes',movie?'':data.number_of_episodes],
   ['Networks',data.networks?.map(n=>n.name).join(', ')],['Production',data.production_companies?.map(c=>c.name).join(', ')]
  ];
  const credits=(label,people,role)=>people?.length?`<h3>${label}</h3><div class="tmdb-people">${people.map(person=>`<article>${creditPhoto(person)}<strong dir="auto">${esc(person.name)}</strong><small dir="auto">${esc(person[role])}</small></article>`).join('')}</div>`:'';
  const section=route.section||'overview';
  const galleryItems=[
   detailImage(data.poster_path,'Poster'),detailImage(data.backdrop_path,'Backdrop'),
   ...tmdbArtwork(data)
  ];
  
  const overview=`
   ${data.tagline?`<p dir="auto"><em>${esc(data.tagline)}</em></p>`:''}
   <p dir="auto">${esc(data.overview||result.overview||'No synopsis available.')}</p>
   <dl>${facts.filter(([,value])=>value).map(([label,value])=>`<div><dt>${label}</dt><dd dir="auto">${esc(label==='Runtime'?value+' min':value)}</dd></div>`).join('')}</dl>
   ${existing?button('Open in library','title','chevron-right',true,attr('id',existing.id)):button('Add to library','tmdb-result','plus',false,attr('id',id)+' '+attr('type',type))}
  `;
  const panel=section==='images'?detailGallery(galleryItems):section==='cast'?
   (credits('Cast',data.credits?.cast,'character')+credits('Crew',data.credits?.crew,'job')||emptyBlock('No credits available','')):overview;
  return screen(`<div class="tmdb-preview-content cinema-detail">
   ${cinemaHeader(result.title,{
    poster:detailImage(data.poster_path||result.posterPath,'Poster').src,
    backdrop:detailImage(data.backdrop_path,'Backdrop').src,
    meta:[date?.slice(0,4),movie?minutesLabel(data.runtime):data.number_of_seasons?quantity(data.number_of_seasons,'season'):'',data.vote_count?'★ '+Number(data.vote_average).toFixed(1):'']
   })}
   ${tabs([['overview','Overview'],['cast','Cast & crew'],['images','Images']],section,'detail-tab')}
   <div class="detail-tab-panel">${panel}</div>
  </div>`);
}
async function performTmdbSearch(query,type='ALL',page=1){query=query.replace(/\.+/g,' ').replace(/\s+/g,' ').trim();if(!query){document.querySelector('#tmdb-query')?.focus();showToast('Enter a movie or series title.');return;}const epoch=++tmdbEpoch,append=page>1&&tmdbSearch.query===query&&tmdbSearch.type===type;
route.tmdbQuery=query;route.tmdbType=type;tmdbSearch={...tmdbSearch,query,type,loading:true,error:'',results:append?tmdbSearch.results:[],page:append?tmdbSearch.page:0,totalPages:append?tmdbSearch.totalPages:0};render(true);
try{const result=await api('/api/admin/tmdb/search',{query,type,page});if(epoch!==tmdbEpoch)return;const combined=append?[...tmdbSearch.results,...result.results]:result.results;const seen=new Set();tmdbSearch={query,type,page:result.page,totalPages:result.totalPages,results:combined.filter(t=>{const key=t.type+':'+t.tmdbId;if(seen.has(key))return false;seen.add(key);return true;}),loading:false,error:''};}
catch(e){if(epoch!==tmdbEpoch)return;tmdbSearch.loading=false;tmdbSearch.error=e.message;}
if(route.view==='tmdb')render(append);
}
let loadingLibraryRoute=null;
function librarySkeleton(){
 return `<div class="grid library-skeleton" role="status" aria-label="Loading library">${Array.from({length:6},(_,index)=>`<div aria-hidden="true" style="--card-delay:${Math.floor(index/2)*65}ms"><div class="library-skeleton-poster tmdb-shimmer"></div><span class="tmdb-shimmer"></span><span class="tmdb-shimmer"></span></div>`).join('')}</div>`;
}
const libraryType=()=>route.tab==='Series'?'SERIES':'MOVIE';
function libraryOrderKey(){return 'sibitv-order-'+route.tab;}
function savedLibraryOrder(){
 if(route.reordering&&libraryOrderDraft.length)return libraryOrderDraft.map(title=>title.id);
 const shared=state.titles.filter(title=>title.type===libraryType()&&Number.isInteger(title.libraryPosition));
 if(shared.length)return shared.map(title=>title.id);
 try{
  const order=JSON.parse(localStorage.getItem(libraryOrderKey()));
  return Array.isArray(order)?order:null;
 }catch{return null;}
}
let libraryOrderDraft=[];
function orderedLibraryTitles(){
 const positions=new Map((savedLibraryOrder()||[]).map((id,index)=>[id,index]));
 return state.titles.filter(title=>title.type===libraryType())
  .sort((a,b)=>(positions.get(a.id)??Infinity)-(positions.get(b.id)??Infinity)||(b.addedAt||0)-(a.addedAt||0));
}
async function saveLibraryOrder(titles){
 const key=libraryOrderKey(),selectedRoute=route;
 const result=await api('/api/admin/title-order',{type:libraryType(),ids:titles.map(title=>title.id)});
 state.titles=result.titles;
 try{localStorage.removeItem(key);}catch{}
 if(route!==selectedRoute)return;
 filter='all';sort='manual';search='';
 if(modal.open)modal.close();
 if(route.reordering)await transitionGridControls(false,true,true);
 else render();
}
let titlePress;
let ignoreTitleClick;
function closeTitleOrderMenu(){
 root.querySelector('.title-order-menu')?.remove();
 root.querySelector('.title-order-backdrop')?.remove();
}
function openTitleOrderMenu(card){
 if(!card.isConnected||modal.open||root.querySelector('.title-order-menu'))return;
 ignoreTitleClick=card;
 const menu=document.createElement('div');
 menu.className='title-order-menu';
 const title=titleById(card.dataset.id);
 const id=attr('id',card.dataset.id);
 const files=(title?.files||[]).filter(file=>video(file)&&(title.type==='MOVIE'||file.matched));
 const watched=title?.manuallyWatched||(title?.type==='MOVIE'?files.some(file=>file.watched):files.length>0&&files.every(file=>file.watched));
 menu.innerHTML=`
  <button type="button" ${act('title',id)}>${ic('info')} View details</button>
  <button type="button" ${act('library-title-first',id)}>${ic('arrow-up')} Move to top</button>
  <button type="button" ${act('library-title-watched',id+' '+attr('watched',!watched))}>${ic(watched?'rotate-ccw':'check')} ${watched?'Mark as unwatched':'Mark as watched'}</button>
  ${title?.type==='MOVIE'?`<button type="button" class="bad" ${act('remove-title',id)}>${ic('trash-2')} Remove from library</button>`:''}
  <button type="button" ${act('close-title-order-menu')}>${ic('x')} Close</button>`;
 const backdrop=document.createElement('div');
 backdrop.className='title-order-backdrop';
 backdrop.addEventListener('click',closeTitleOrderMenu);
 root.append(backdrop,menu);
 const bounds=card.getBoundingClientRect();
 menu.style.left=Math.max(8,Math.min(bounds.left,innerWidth-menu.offsetWidth-8))+'px';
 menu.style.top=Math.max(8,Math.min(bounds.top+8,innerHeight-menu.offsetHeight-8))+'px';
 icons();
}
root.addEventListener('scroll',closeTitleOrderMenu,true);
document.addEventListener('keydown',event=>{if(event.key==='Escape')closeTitleOrderMenu();});
root.addEventListener('pointerdown',event=>{
 const card=event.target.closest('#library-grid .media-card');
 if(route.reordering||!card||event.button!==0||!event.isPrimary)return;
 ignoreTitleClick=null;
 const timer=setTimeout(()=>openTitleOrderMenu(card),430);
 titlePress={timer,x:event.clientX,y:event.clientY};
});
function cancelTitlePress(){clearTimeout(titlePress?.timer);titlePress=null;}
root.addEventListener('pointermove',event=>{
 if(titlePress&&Math.hypot(event.clientX-titlePress.x,event.clientY-titlePress.y)>9)cancelTitlePress();
});
document.addEventListener('pointerup',cancelTitlePress);
document.addEventListener('pointercancel',cancelTitlePress);
root.addEventListener('contextmenu',event=>{const card=event.target.closest('#library-grid .media-card');if(!card)return;event.preventDefault();cancelTitlePress();if(!route.reordering)openTitleOrderMenu(card);});
let gridDrag;
root.addEventListener('pointerdown',event=>{
 const grip=event.target.closest('.grid-orderable .library-card-art');
 if(!grip||!event.isPrimary||event.button!==0)return;
 event.preventDefault();
 const card=grip.closest('.media-card');
 const bounds=card.getBoundingClientRect(),ghost=card.querySelector('.library-card-art').cloneNode(true);
 ghost.classList.add('grid-order-ghost');
 ghost.style.width=bounds.width+'px';
 ghost.setAttribute('aria-hidden','true');
 root.append(ghost);
 gridDrag={id:event.pointerId,card,ghost,x:event.clientX,y:event.clientY,
  offsetX:event.clientX-bounds.left,offsetY:event.clientY-bounds.top};
 root.setPointerCapture(event.pointerId);
 card.classList.add('grid-order-selected');
 gridDrag.frame=requestAnimationFrame(updateGridDrag);
});
root.addEventListener('pointermove',event=>{
 if(gridDrag?.id!==event.pointerId)return;
 gridDrag.x=event.clientX;
 gridDrag.y=event.clientY;
});
function updateGridDrag(){
 if(!gridDrag)return;
 const {card,ghost,x,y,offsetX,offsetY}=gridDrag;
 ghost.style.transform=`translate3d(${x-offsetX}px,${y-offsetY}px,0)`;
 const content=card.closest('.content');
 if(!content){ghost.remove();gridDrag=null;return;}
 const bounds=content.getBoundingClientRect();
 if(y>bounds.bottom-52)content.scrollTop+=14;
 if(y<bounds.top+72)content.scrollTop-=14;
 const grid=card.parentElement;
 const gridBounds=grid.getBoundingClientRect();
 const target=y>=bounds.top&&y<bounds.bottom&&[...grid.children].find(item=>{
  const left=gridBounds.left+item.offsetLeft,top=gridBounds.top+item.offsetTop;
  return x>=left&&x<left+item.offsetWidth&&y>=top&&y<top+item.offsetHeight;
 });
 if(target&&target!==card){
  const from=libraryOrderDraft.findIndex(title=>title.id===card.dataset.id);
  const to=libraryOrderDraft.findIndex(title=>title.id===target.dataset.id);
  if(from>=0&&to>=0){
   libraryOrderDraft.splice(to,0,libraryOrderDraft.splice(from,1)[0]);
   const siblings=[...card.parentElement.children].slice(Math.min(from,to),Math.max(from,to)+1).filter(item=>item!==card);
   const before=siblings.map(item=>[item.offsetLeft,item.offsetTop]);
   if(to>from)target.after(card);else target.before(card);
   if(!matchMedia('(prefers-reduced-motion: reduce)').matches){
    siblings.forEach((item,index)=>{
     const [left,top]=before[index];
     const dx=left-item.offsetLeft,dy=top-item.offsetTop;
     item.getAnimations().forEach(animation=>animation.cancel());
     item.animate([{transform:`translate(${dx}px,${dy}px)`},{transform:'none'}],
      {duration:145,easing:'ease-out'});
    });
   }
  }
 }
 gridDrag.frame=requestAnimationFrame(updateGridDrag);
}
root.addEventListener('lostpointercapture',event=>{
 if(gridDrag?.id!==event.pointerId)return;
 cancelAnimationFrame(gridDrag.frame);
 gridDrag.ghost.remove();
 gridDrag.card.classList.remove('grid-order-selected');
 gridDrag=null;
});
async function transitionGridControls(reordering,preserve=true,keepGrid=false){
 const selectedRoute=route;
 const toolbar=root.querySelector('.library-actions');
 const motion=toolbar&&!matchMedia('(prefers-reduced-motion: reduce)').matches;
 if(motion){
  const exit=toolbar.animate([{opacity:1,transform:'translateY(0)'},{opacity:0,transform:'translateY(-5px)'}],
   {duration:110,easing:'ease-in',fill:'forwards'});
  await exit.finished.catch(()=>{});
 }
 if(route!==selectedRoute)return;
 if(reordering)route.reordering=true;
 else delete route.reordering;
 if(keepGrid&&toolbar?.isConnected){
  const template=document.createElement('template');
  template.innerHTML=libraryView();
  toolbar.replaceChildren(...template.content.querySelector('.library-actions').childNodes);
  root.querySelector('#library-grid')?.classList.remove('grid-orderable');
  toolbar.getAnimations().forEach(animation=>animation.cancel());
  icons();
 }else render(preserve);
 if(motion)root.querySelector('.library-actions')?.animate(
  [{opacity:0,transform:'translateY(5px)'},{opacity:1,transform:'translateY(0)'}],
  {duration:160,easing:'ease-out'}
 );
}
function libraryView(){const type=route.tab==='Series'?'SERIES':'MOVIE';let items=state.titles.filter(t=>t.type===type);const total=items.length;const allVideos=items.flatMap(t=>t.files||[]).filter(video);items=items.filter(t=>t.title.toLowerCase().includes(search.toLowerCase())&&(filter!=='unmatched'||(t.files||[]).some(f=>video(f)&&!f.matched)));const activeSort=filter==='recent'?'added-desc':sort;
items.sort((a,b)=>{
 if(activeSort==='name')return a.title.localeCompare(b.title);
 if(activeSort==='rating')return (b.rating||0)-(a.rating||0);
 if(activeSort.startsWith('year-')){
  const year=title=>Number(String(title.releaseDate||'').slice(0,4))||0;
  const first=year(a),second=year(b);
  if(!first||!second)return Number(!first)-Number(!second);
  return activeSort==='year-asc'?first-second:second-first;
 }
 return activeSort==='added-asc'?(a.addedAt||0)-(b.addedAt||0):(b.addedAt||0)-(a.addedAt||0);
});
const order=savedLibraryOrder();
if(order&&activeSort==='manual'){
 const positions=new Map(order.map((id,index)=>[id,index]));
 items.sort((a,b)=>(positions.get(a.id)??Infinity)-(positions.get(b.id)??Infinity));
}
const actions=route.reordering
 ? iconbutton('check','save-library-order','Save order')+iconbutton('x','cancel-grid-order','Cancel reorder')
 : iconbutton(route.showLibrarySearch?'x':'search','toggle-library-search',route.showLibrarySearch?'Close library search':'Search library','aria-expanded="'+!!route.showLibrarySearch+'"')+iconbutton('plus','add','Add title','','add')+iconbutton('ellipsis-vertical','library-menu','Library options');
const head=`${brand()}<div class="heading"><div><h1>${route.tab}</h1><p>${!total?'Your personal collection':type==='SERIES'?total+' series · '+quantity(allVideos.length,'episode'):quantity(total,'movie')}</p></div><div class="library-actions">${actions}</div></div>`;
if(loadingLibraryRoute===route)return screen(head+librarySkeleton());
if(!total)return screen(`${head}<div class="center empty-state"><div class="bigicon">${ic(type==='SERIES'?'layers-2':'film')}</div><h1>Your library starts here</h1><p>Add a TMDB ID, choose the ${type==='SERIES'?'series':'movie'}’s folder and we’ll take care of the details.</p><div style="width:100%;margin-top:28px">${button('Add your first '+(type==='SERIES'?'series':'movie'),'add','plus')}</div><div class="sub" style="margin-top:18px">Files stay on your phone. Your TV streams them.</div></div>`);
return screen(`${head}${route.showLibrarySearch?`<div class="search">${ic('search')}<input id="search" placeholder="Search ${route.tab.toLowerCase()}" value="${esc(search)}" autocomplete="off" aria-label="Search library"><button class="end" aria-label="Filter and sort" ${act('library-search-sort')}>${ic('sliders-horizontal')}</button></div>`:''}${tabs([['all','All '+route.tab.toLowerCase()],['recent','Recently added'],['unmatched','Unmatched']],filter,'filter')}<div id="library-grid" class="grid${route.reordering?' grid-orderable':''}">${cards(items,type)}</div>${!items.length?emptyBlock('No matching titles','Try another search or filter.'):''}`)}
function viewingStatus(files,total=1,series=false,onPoster=false){
 const watched=files.filter(file=>file.watched);
 const completed=series?new Set(watched.map(file=>file.season+':'+file.episode)).size:watched.length;
 if(total>0&&completed>=total)return onPoster?watchedPosterBadge:'<span class="viewing-status complete">Watched</span>';
 if(onPoster&&!completed&&!files.some(file=>file.position>0))return '';
 const percent=Math.min(99,Math.max(1,Math.round(Math.max(0,...files.map(file=>file.duration>0?file.position/file.duration:0))*100)));
 if(completed||files.some(file=>file.position>0)){
  if(onPoster){
   const progress=series&&total>0?Math.max(1,Math.round(completed/total*100),completed?0:percent):percent;
   return `<progress class="poster-watch-progress" max="100" value="${progress}" aria-label="Watch progress"></progress>`;
  }
  const label=series?'In progress':files.some(file=>file.duration>0)?'In progress · '+percent+'%':'In progress';
  return `<span class="viewing-status in-progress">${label}</span>`;
 }
 return '<span class="viewing-status">Unwatched</span>';
}
const watchedPosterBadge='<span class="poster-watched" role="img" aria-label="Watched">✓</span>';
function posterViewingStatus(t,files=(t.files||[]).filter(video)){
 const type=t.type;
 return t.manuallyWatched?watchedPosterBadge:viewingStatus(type==='SERIES'?files.filter(f=>f.matched&&f.season>0):files,type==='SERIES'?(t.seasons||[]).filter(season=>season.season_number>0).reduce((sum,season)=>sum+Number(season.episode_count||0),0):1,type==='SERIES',true);
}
function cards(items,type){return items.map(t=>{const files=(t.files||[]).filter(video),seasons=new Set(files.filter(f=>f.matched).map(f=>f.season)).size;const status=posterViewingStatus(t,files);return `<button class="media-card" ${act('title',attr('id',t.id))}><div class="library-card-art">${poster(t)}<span class="poster-viewing-status">${status}</span></div><div class="cardname">${esc(t.title)}</div><div class="sub">${esc(fmtDate(t.releaseDate))} · ${type==='SERIES'?seasons+' linked season'+(seasons===1?'':'s'):files.length+' version'+(files.length===1?'':'s')}</div>${files.some(f=>!f.matched)?'<div class="subtitle-line">Needs matching</div>':''}</button>`}).join('')}
function detailsView(){const t=currentTitle();if(!t)return missing();const series=t.type==='SERIES',tab=route.section||'overview',files=t.files||[],vids=files.filter(video);let body='';
if(tab==='seasons'){const seasons=t.seasons||[];body=`<p>${quantity(vids.length,'video file')} in your library</p>${seasons.length?seasons.map(s=>{const n=vids.filter(f=>f.matched&&f.season===s.season_number).length;return `<button class="season" ${act('season',attr('season',s.season_number))}><span class="season-poster">${s.poster_path||posterSrc(t)?`<img src="${esc(s.poster_path?'https://image.tmdb.org/t/p/w154'+s.poster_path:posterSrc(t))}" alt="" loading="lazy">`:''}</span><span class="grow"><h3>${esc(s.name)}</h3><p>${s.episode_count} episodes · ${esc(fmtDate(s.air_date))}</p><span class="sub">${quantity(n,'file')} linked</span></span>${ic('chevron-right')}</button>`}).join(''):emptyBlock('No seasons loaded','Refresh the details from TMDB.')}`;}
else body=`<div class="eyebrow">OVERVIEW</div><p class="overview">${summary(t.overview,302)}</p><section class="library-status-card"><div class="library-status-heading"><h3>Library status</h3><span class="tag">${vids.length?'Files linked':'No video files'}</span></div><div class="cinema-file-facts">${kv('Source folder',t.hasFolder?t.folderName||'Linked folder':'Not linked')}${kv('Video files',vids.length?quantity(vids.length,'file')+' · '+bytes(vids.reduce((s,f)=>s+Math.max(0,f.size),0)):'0 files')}${kv('Subtitles',files.filter(f=>!video(f)).length+' files')}${kv('TMDB ID',t.tmdbId)}</div><div class="topmargin">${button(t.hasFolder?'Change folder':'Add folder','link-folder','folder-open',true)}</div></section><div class="footertext">Metadata provided by TMDB</div>`;
if(tab==='files')body=filesPanel();
if(tab==='cast')body=castPanel();
const artwork=[
 detailImage(t.posterPath,'Poster').src?detailImage(t.posterPath,'Poster'):{src:t.posterUrl,label:'Poster'},
 detailImage(t.backdropPath,'Backdrop').src?detailImage(t.backdropPath,'Backdrop'):{src:t.backdropUrl,label:'Backdrop'}
];
if(tab==='images'){
 const entry=libraryArtwork.get(t.id);
 if(!entry)queueMicrotask(()=>{if(route.view==='details'&&route.id===t.id&&route.section==='images')void loadLibraryArtwork();});
 body=detailGallery([...artwork,...(entry?.images||[])]);
 if(!entry?.images&&!entry?.error)body='<div class="detail-tab-skeleton" role="status" aria-label="Loading images"><span class="tmdb-shimmer"></span><span class="tmdb-shimmer"></span></div>';
 if(entry?.error)body+=`<p role="alert">${esc(entry.error)}</p>`+button('Retry images','retry-detail-images','rotate-cw',true);
}
const backdrop=artwork[1].src;
return screen(`<div class="library-detail-content cinema-detail">${cinemaHeader(t.title,{
 poster:posterSrc(t),backdrop,
 meta:[t.releaseDate?.slice(0,4),series?quantity((t.seasons||[]).filter(season=>season.season_number>0).length,'season'):minutesLabel(t.runtime),t.rating?'★ '+Number(t.rating).toFixed(1):''],
 menu:true
})}${tabs(series?[['overview','Overview'],['seasons','Seasons <span class="tab-count">'+(t.seasons||[]).length+'</span>'],['files','Files'],['cast','Cast & crew'],['images','Images']]:[['overview','Overview'],['files','Files <span class="tab-count">'+files.length+'</span>'],['cast','Cast & crew'],['images','Images']],tab,'detail-tab')}<div class="detail-tab-panel">${body}</div></div>`)}
function posterSrc(t){return t.posterUrl||(/^\/[a-zA-Z0-9._-]+$/.test(t.posterPath||'')?'https://image.tmdb.org/t/p/w342'+t.posterPath:'')}
function filesPanel(){const t=currentTitle();if(!t)return missing();const all=t.files||[],files=all.filter(f=>fileFilter==='all'||(fileFilter==='video'?video(f):!video(f)));return `${tabs([['all','All files'],['video','Video'],['subtitles','Subtitles']],fileFilter,'file-filter')}${files.length?files.map(f=>`<button class="file file-button" ${act('file',attr('file',f.id))}><span class="fileicon">${ic(video(f)?'file-video':'captions')}</span><span style="min-width:0;flex:1"><span class="filename">${esc(f.filename)}</span><span class="sub" style="display:block">${esc(fileMeta(f,t))}</span>${!f.matched&&video(f)?'<span class="warn" style="font-size:10px">Needs matching</span>':''}${f.subtitleFor?'<span class="sub" style="display:block">Linked to a video</span>':''}</span><span class="check ${f.matched?'':'dim'}">${ic(f.matched?'check':'minus')}</span></button>`).join(''):emptyBlock('No files in this filter','Choose another file type.')}<div class="panel quiet"><div class="row">${ic('folder-open')}<div><h3>Linked folder</h3><p>${esc(t.folderName||'No folder linked')}</p></div></div><div class="line"></div><button class="link" ${act('link-folder')}>${t.hasFolder?'Change folder':'Add folder'}</button>${t.hasFolder?'<button class="link" style="margin-left:20px" data-action="rescan">Rescan folder</button>':''}</div>${alertBox('Files stay in their original folder. Removing a library item keeps the original files.')}`}
function filesView(){const t=currentTitle();if(!t)return missing();const all=t.files||[],files=all.filter(f=>fileFilter==='all'||(fileFilter==='video'?video(f):!video(f)));return screen(`${topbar(t.type==='MOVIE'?'Movie files':'Series files')}<div class="row" style="margin:18px 0 25px"><div class="mini" style="width:60px">${poster(t)}</div><div><h2>${esc(t.title)}</h2><p>${quantity(all.filter(video).length,'video file')} · ${quantity(all.filter(f=>!video(f)).length,'subtitle')}</p></div></div>${filesPanel()}`)}
function fileMeta(f,t){const info=f.info||{};return (video(f)?(info.height>=2160?'4K UHD · ':info.height>=1080?'Full HD · ':info.height?info.height+'p · ':'')+(t?.type==='SERIES'&&f.matched?'S'+String(f.season).padStart(2,'0')+'E'+String(f.episode).padStart(2,'0')+' · ':''):'Subtitle · ')+bytes(f.size)}
function episodeView(){const t=currentTitle();if(!t)return missing();const key=t.id+':'+route.season,s=(t.seasonDetails||[]).find(season=>season.season_number===route.season)||seasonCache.get(key);return screen(`${topbar('Season '+route.season)}<div class="row" style="margin:20px 0 25px"><div class="mini" style="width:65px">${poster(t)}</div><div><div class="eyebrow">${esc(t.title)}</div><h1>Season ${route.season}</h1><p>${s?(s.episodes||[]).length+' episodes · '+fmtDate(s.air_date):'Loading episode details…'}</p></div></div>${tabs([['episodes','Episodes'],['files','Folder']],route.section||'episodes','episode-tab')}<div class="season-content">${route.section==='files'?(t.files||[]).filter(f=>f.season===route.season).map(f=>`<button class="file file-button" ${act('file',attr('file',f.id))}>${ic('file-video')}<span class="filename">${esc(f.filename)}</span>${ic('chevron-right')}</button>`).join(''):!s&&!route.seasonError?librarySkeleton():!s?`<div class="spincenter">${ic('loader-circle')}<p>${esc(route.seasonError||'Reading TMDB episode details…')}</p>${route.seasonError?button('Try again','retry-season','rotate-cw',true):''}</div>`:(s.episodes||[]).map(e=>{const episodeFiles=(t.files||[]).filter(f=>video(f)&&f.matched&&f.season===route.season&&f.episode===e.episode_number),f=episodeFiles[0];return `<button class="episode" ${act(f?'file':'unlinked-episode',f?attr('file',f.id):attr('episode',e.episode_number))}><span class="epnum">${String(e.episode_number).padStart(2,'0')}</span><span style="flex:1"><h3 style="font-size:13px">${esc(e.name)}</h3><span class="sub" style="display:block">S${String(route.season).padStart(2,'0')}E${String(e.episode_number).padStart(2,'0')} · ${e.runtime?e.runtime+' min':'Runtime unknown'}</span><span class="sub" style="display:block;color:${f?'#65c596':'#8b8b96'}">${ic(f?'check':'minus')}${f?' File matched':' No file linked'}</span>${viewingStatus(episodeFiles)}</span>${ic('chevron-right')}</button>`}).join('')}</div>`)}
function castPanel(){const t=currentTitle();if(!t)return missing();const kind=(route.view==='details'?route.creditKind:route.section)||'cast',people=t[kind]||[];return `${tabs([['cast','Cast'],['crew','Crew']],kind,'cast-tab')}${people.length?people.map(p=>`<div class="castrow">${creditPhoto(p)}<div style="margin-left:12px"><h3 style="font-size:13px">${esc(p.name)}</h3><p style="font-size:12px">${esc(p.character||p.job||'')}</p></div></div>`).join(''):emptyBlock('No credits loaded','Use Refresh from TMDB to load credits.')}<div class="footertext">Cast information from TMDB</div>`}
function castView(){const t=currentTitle();if(!t)return missing();const kind=route.section||'cast',people=t[kind]||[];return screen(`${topbar('Cast & crew')}<div class="row" style="margin:17px 0 26px"><div class="mini" style="width:48px">${poster(t)}</div><div><h3>${esc(t.title)}</h3><p>${esc(fmtDate(t.releaseDate))} · Cast & crew</p></div></div>${castPanel()}`)}
function addView(){return screen(`${step(1,'Add a title','Start with its TMDB ID. We’ll find the correct details and artwork.')}<div class="form-width"><span class="label">Content type</span><div class="seg"><button class="${route.type!=='SERIES'?'on':''}" ${act('type',attr('value','MOVIE'))}>Movie</button><button class="${route.type==='SERIES'?'on':''}" ${act('type',attr('value','SERIES'))}>TV series</button></div>${field('TMDB ID','tmdb-id',route.tmdbId||'','number','min="1" inputmode="numeric" placeholder="e.g. 438631" autocomplete="off"')}<div class="hint">Find the numeric ID in the movie or series URL on TMDB.</div><button class="link topmargin" data-action="open-tmdb">Search TMDB by title</button><div class="panel quiet" style="margin-top:30px"><div class="row">${ic('database')}<div><h3>Details from TMDB</h3><p>Title, artwork, cast and episode information are filled in automatically.</p></div></div></div><div class="row" style="margin:26px 0;align-items:start;color:#888894">${ic('folder')}<p>Folder selection is optional. You can link or change it later from the title details.</p></div></div>`,bottom('Find title','find-title','search'))}
function previewView(){const w=state.workflow,t=w.metadata;if(!t)return addView();return screen(`${step(2,'Is this the right title?','Check the details before linking files on your phone.')}${hero(t)}<div class="panel quiet"><p class="overview">${summary(t.overview,244)}</p></div>${kv('TMDB ID',w.tmdbId)}${kv('Original language',language(t.originalLanguage))}${kv('Release date',t.releaseDate||'Unknown')}<div class="row" style="justify-content:center;margin-top:23px"><button class="link" ${act('add')}>Use a different TMDB ID</button></div><div class="row" style="justify-content:center;margin-top:20px"><button class="link" data-action="save-title-only">Save without a folder</button></div>`,bottom('Confirm title','confirm-title','check'))}
function folderActions(w){return `<div class="bottomaction folder-actions">${button(w.folderUri?(w.editingId?'Save folder':'Scan folder'):'Select folder',w.folderUri?(w.editingId?'save-folder':'scan'):'pick-folder',w.folderUri?(w.editingId?'check':'scan-line'):'folder-open')}${!w.editingId?button('Skip for now',w.titleSaved?'finish-import':'save-title-only','',true):''}</div>`}
function folderView(){const w=state.workflow,t=w.metadata;if(!t)return addView();return screen(`${w.titleSaved?topbar('Added to library')+ '<div class="step"><h1>Link a folder?</h1><p>You can choose a folder now or link it later.</p></div>':step(3,'Link a folder (optional)','Choose the folder that contains this '+(w.type==='SERIES'?'series':'movie')+' and its subtitles.')}<div class="row" style="margin-bottom:24px"><div class="mini" style="width:48px">${poster(t)}</div><div><h3>${esc(t.title)}</h3><p>${fmtDate(t.releaseDate)} · ${w.type==='SERIES'?'TV series':'Movie'}</p></div></div><div class="panel ${w.folderUri?'highlight':''}" style="padding:23px"><div class="accenticon">${ic('folder-open')}</div><h2 style="margin-top:20px">${esc(w.folderName||'Choose a folder')}</h2><p>${w.folderUri?'Folder access granted by Android':'Select a folder on this phone'}</p><div class="line"></div><button class="link" ${act('pick-folder')}>${w.folderUri?'Choose another folder':'Select folder'}</button></div><div class="checkrow">${ic(state.settings.scanSubfolders?'check':'minus')} ${state.settings.scanSubfolders?'Include':'Exclude'} subfolders</div><div class="checkrow">${ic(state.settings.findSubtitles?'check':'minus')} ${state.settings.findSubtitles?'Find video and subtitle files':'Find video files'}</div>${w.editingId?'<p class="hint">Existing library file links and original files are kept when you change the folder.</p>':''}${w.editingId&&w.folderUri?'<div class="row" style="justify-content:center;margin:18px 0"><button class="link" data-action="scan">Scan and review files</button></div>':''}${alertBox('Android asks you to allow access to this folder. Your files won’t be moved or copied.','shield-check')}`,folderActions(w))}
function progressView(){const w=state.workflow,loading=route.view==='loading',importing=route.view==='importing';return screen(`${topbar(loading?'Finding title':importing?'Adding to library':'Scanning folder')}<div class="center"><div class="bigicon">${ic(loading?'database':importing?'library-big':'scan-line')}</div><h1>${loading?'Finding your title':importing?'Adding your files':'Finding your files'}</h1><p>${loading?'Reading details and artwork from TMDB.':importing?'Linking your files and reading media information.':'Checking '+(w.folderName||'the selected folder')+' and its subfolders.'}</p></div><div class="panel" style="margin-top:35px"><div class="row between"><h3 style="margin:0">${loading?'TMDB lookup':importing?'Import progress':'Folder scan'}</h3><span class="gold">${importing&&w.total?w.processed||0:'Working…'}${importing&&w.total?' / '+w.total:''}</span></div><div class="progress ${importing&&w.total?'':'indeterminate'}" style="margin-top:17px"><i style="${importing&&w.total?'width:'+Math.round((w.processed||0)/w.total*100)+'%':''}"></i></div><div class="progress-text">${loading?'Waiting for TMDB response…':importing?'Original files are kept in their folder.':'Checking available media files…'}</div></div>`,bottom(loading?'Cancel lookup':importing?'Cancel import':'Cancel scan','cancel-work','x'))}
function reviewView(){const w=state.workflow,files=w.files||[];const count=selectedFiles.size,total=[...selectedFiles].reduce((n,i)=>n+Math.max(0,files[i]?.size||0),0);return screen(`${step(4,'Review your files','Select the files to add. Nothing will be moved or copied.')}<div class="row between" style="margin-bottom:15px"><span class="muted" id="selection-summary" style="font-size:12px">${quantity(count,'file')} selected · ${bytes(total)}</span><button class="link" ${act('select-all')}>${count===files.length?'Clear selection':'Select all'}</button></div>${files.map((f,i)=>`<label class="file"><span class="fileicon">${ic(f.subtitle?'captions':'file-video')}</span><span style="min-width:0;flex:1"><span class="filename">${esc(f.name)}</span><span class="sub" style="display:block">${f.subtitle?'Subtitle':w.type==='MOVIE'?'Movie':f.episode?'S'+f.season+'E'+f.episode:'Needs matching'} · ${bytes(f.size)}</span></span><input type="checkbox" data-file-index="${i}" ${selectedFiles.has(i)?'checked':''} aria-label="Include ${esc(f.name)}"></label>`).join('')}<div class="panel quiet"><div class="row">${ic('folder-open')}<div><h3>${esc(w.folderName)}</h3><p>${quantity(files.length,'supported file')} found</p></div></div></div>${alertBox('Existing files are recognized automatically and won’t be added twice.','check-check')}`,bottom('Add '+count+' file'+(count===1?'':'s')+' to library','import','plus',!count))}
function matchView(){const f=currentFile(),t=currentTitle();if(!f||!t)return missing();const season=route.matchSeason??f.season,key=t.id+':'+season,s=(t.seasonDetails||[]).find(item=>item.season_number===season)||seasonCache.get(key),selectedEpisode=route.matchEpisode??f.episode,ep=s?.episodes?.find(e=>e.episode_number===Number(selectedEpisode));return screen(`${topbar('Match an episode')}${!f.matched?`<div style="margin-top:15px">${alertBox('This file needs a confirmed season and episode match.','circle-alert')}</div>`:''}<div class="panel quiet"><div class="row"><span class="fileicon">${ic('file-video')}</span><div style="min-width:0"><h3 style="overflow-wrap:anywhere">${esc(f.filename)}</h3><p>${bytes(f.size)}</p></div></div></div><span class="label">Series</span><div class="input">${esc(t.title)}<span class="muted">TMDB ${t.tmdbId}</span></div><label class="label" for="match-season">Season</label><select class="input" id="match-season">${(t.seasons||[]).map(x=>`<option value="${x.season_number}" ${x.season_number===Number(season)?'selected':''}>${esc(x.name)}</option>`).join('')}</select><label class="label" for="match-episode">Episode</label><select class="input" id="match-episode" ${!s?'disabled':''}>${s?(s.episodes||[]).map(x=>`<option value="${x.episode_number}" ${x.episode_number===Number(selectedEpisode)?'selected':''}>${String(x.episode_number).padStart(2,'0')} · ${esc(x.name)}</option>`).join(''):'<option>Reading TMDB episodes…</option>'}</select><div class="panel quiet matchpreview"><div class="eyebrow">TMDB MATCH</div><h3>${esc(ep?.name||route.seasonError||'Choose an episode')}</h3><p>${ep?'Season '+season+' · Episode '+selectedEpisode+(ep.runtime?' · '+ep.runtime+' min':''):'Only episodes listed by TMDB can be matched.'}</p>${route.seasonError?'<button class="link topmargin" data-action="retry-season">Try again</button>':''}</div>`,bottom('Save match','save-match','check'))}
function successView(){const w=state.workflow,t=titleById(w.importedId)||w.metadata;if(!t)return missing();const files=t.files||[],vids=files.filter(video);return screen(`${topbar('Added to library')}<div class="center"><div class="bigicon">${ic('check-check')}</div><h1>${esc(t.title)} ${w.metadataOnly?'added':'is ready'}</h1><p>${w.metadataOnly?'Metadata saved. You can add or change its folder later from the title details.':'Your files are linked and available to the TV while the phone server is running.'}</p><div class="mini" style="width:115px;margin:25px 0 10px">${poster(t)}</div><h3>${esc(t.title)}</h3><p style="margin-top:0">${fmtDate(t.releaseDate)} · ${quantity(vids.length,'video file')} · ${quantity(files.length-vids.length,'subtitle')}</p></div><div class="panel quiet">${kv('Metadata','Received from TMDB')}${kv('Files',w.metadataOnly?(t.hasFolder?'Existing links kept':'No folder linked yet'):w.importedCount+' linked successfully')}${kv('Phone server',state.server.running?'Online':'Offline')}</div>`,bottom('Back to '+(w.type==='SERIES'?'series':'movies'),'finish-import','arrow-right'))}
function serverView(){const s=state.server,devices=s.devices||[],online=devices.filter(d=>Date.now()-d.lastSeen<120000),files=state.titles.flatMap(t=>t.files||[]),address=s.address?s.address+':'+s.port:'No local network';return screen(`${brand()}<div class="heading"><div><h1>Server</h1><p>Your phone, your media source.</p></div></div><div class="serverhero"><div class="accenticon">${ic('server')}</div><h2>${s.running?'Sharing your library':'Sharing is stopped'}</h2><p><i class="dot" style="margin-right:5px;background:${s.running?'#49c58f':'#777780'}"></i>${s.running?(s.address?'Running on your local network':'Connect this phone to Wi-Fi'):'Your library is available on this phone'}</p><div class="metricrow"><div><strong>${state.titles.length}</strong><small>TITLES</small></div><div><strong>${online.length}</strong><small>TV CONNECTED</small></div><div><strong>${s.address?'LAN':'Offline'}</strong><small>NETWORK</small></div></div></div>${s.failure?alertBox(s.failure,'circle-alert'):''}${(s.requests||[]).map(r=>`<div class="panel highlight"><h3>${esc(r.name)} wants to connect</h3><p>Allow this TV to read your library?</p><div class="button-row topmargin">${button('Approve','approve','check',false,attr('id',r.id))}${button('Deny','deny','x',true,attr('id',r.id))}</div></div>`).join('')}<div class="section"><h3>Connections</h3><button class="link" ${act('connect')}>Connect a TV</button></div>${devices.length?devices.map(d=>`<div class="panel quiet"><div class="row"><div class="accenticon">${ic('tv')}</div><div><h3>${esc(d.name)}</h3><p>${esc(ago(d.lastSeen))}</p></div><i class="dot" style="margin-left:auto;background:${Date.now()-d.lastSeen<120000?'#49c58f':'#777780'}"></i></div></div>`).join(''):emptyBlock('No TV connected yet','Use Connect a TV to pair your first device.')}<div class="section"><h3>Network addresses</h3>${s.address?`<button class="link" ${act('copy-address')}>Copy</button>`:''}</div>${kv('Watch in browser',s.address?address+'/watch':'Unavailable')}<div class="topmargin">${button('Open Watch','watch','play',true)}</div>${kv('Web admin',address)}${kv('WebDAV',s.address?address+'/dav/':'Unavailable')}${kv('Phone name','SibiTV Phone')}<div class="sub topmargin">${quantity(files.filter(video).length,'video file')} available in your library.</div><div style="margin-top:20px">${button(s.running?'Stop sharing':'Start sharing','toggle-server',s.running?'square':'play',true)}</div>`,nav('Server'))}
function connectView(){const s=state.server,c=code?.code?.split('')||[],address=s.address?s.address+':'+s.port:'No local network';return screen(`${topbar('Connect a TV')}<div class="center"><div class="bigicon">${ic('tv')}</div><h1>Connect your TV</h1><p>Keep the phone and TV on the same Wi-Fi network.</p></div>${!s.running?`<div class="panel quiet"><h3>Start sharing first</h3><p>The phone server must be running to connect a TV.</p><div class="topmargin">${button('Start sharing','toggle-server','play')}</div></div>`:`<div class="panel quiet" style="margin-top:28px"><div class="row"><div class="epnum">1</div><p>Open SibiTV on your webOS TV.</p></div><div class="line"></div><div class="row"><div class="epnum">2</div><p>Select <span style="color:#e3e3e9">SibiTV Phone</span> from available devices.</p></div><div class="line"></div><div class="row"><div class="epnum">3</div><p>Enter this code on your TV.</p></div>${c.length?`<div class="code">${c.map(n=>`<span>${n}</span>`).join('')}</div><div id="code-expiry" class="sub" style="text-align:center">${expiry()}</div>`:'<p class="waiting">Preparing connection code…</p>'}</div>`}${(s.requests||[]).map(r=>`<div class="panel highlight"><h3>${esc(r.name)}</h3><p>Approve this TV connection?</p><div class="button-row topmargin">${button('Approve','approve','check',false,attr('id',r.id))}${button('Deny','deny','x',true,attr('id',r.id))}</div></div>`).join('')}<div class="section"><h3>Can’t find this phone?</h3></div><p>Use the manual connection option on your TV.</p><button class="input" style="margin-top:13px;font-size:13px" ${act('copy-address')}>${esc(address)}${ic('copy')}</button><div class="section"><button class="link" ${act('security')}>View access PIN</button></div>`,bottom('Done','server-home','check'))}
function expiry(){const s=Math.max(0,Math.ceil(((code?.expiresAt||0)-Date.now())/1000));return s?'Code expires in '+String(Math.floor(s/60)).padStart(2,'0')+':'+String(s%60).padStart(2,'0'):'Preparing a new code…'}
async function loadCode(){if(!state.server.running)return;try{code=await api('/api/admin/code');if(route.view==='connect')render(true)}catch(e){showToast(e.message)}}
function settingsView(){return screen(`${brand()}<div class="heading"><div><h1>Settings</h1><p>Manage your library preferences.</p></div></div><div class="eyebrow" style="margin-top:27px">LIBRARY</div>${setting('scan-line','Scan subfolders','Include nested folders','scanSubfolders')}${setting('captions','Find subtitles','SRT, VTT, ASS and SSA','findSubtitles')}${settingLink('database','Metadata provider','TMDB · English','tmdb-settings')}<div class="eyebrow" style="margin-top:26px">SERVER</div>${setting('radio','Keep sharing in background','Show an ongoing notification','background')}${settingLink('key-round','Connection security','Manage TV and admin access','security')}<div class="eyebrow" style="margin-top:26px">ABOUT</div>${settingLink('info','SibiTV Admin','Version '+(state.settings.version||'0.2.0'),'about')}<div class="footertext">Metadata and artwork provided by TMDB.<br>This app is not endorsed or certified by TMDB.</div>`,nav('Settings'))}
function securityView(){return screen(`${topbar('Connection security')}<div class="eyebrow" style="margin-top:23px">CONNECTED DEVICES</div>${(state.server.devices||[]).length?state.server.devices.map(d=>`<div class="panel quiet"><div class="row"><div class="accenticon">${ic('tv')}</div><div><h3>${esc(d.name)}</h3><p>${esc(ago(d.lastSeen))}</p></div></div><div class="line"></div><button class="link bad" ${act('remove-device',attr('id',d.id))}>Disconnect this TV</button></div>`).join(''):emptyBlock('No approved TVs','Connect a TV to manage its access here.')}<div class="section"><h3>Access PIN</h3></div><p>One 4-digit PIN for Watch and web admin.</p><button class="input" style="margin-top:15px" ${act('reveal-password')}><span class="pin-digits ${reveal?'':'mask'}">${reveal?esc(secrets?.adminPassword||''):'••••'}</span>${ic(reveal?'eye-off':'eye')}</button><div class="row" style="margin-top:18px;gap:12px"><button class="link" ${act('copy-password')}>Copy PIN</button><span class="muted">·</span><button class="link" ${act('change-password')}>Change PIN</button></div><div class="topmargin">${button('Generate new PIN','reset-tv-password','refresh-cw',true)}</div><div class="section" style="margin-top:30px"><h3>New connections</h3></div>${setting('shield-check','Require approval','Approve each new TV on this phone','approval')}<div style="margin-top:24px">${alertBox('Only approved TVs or clients with your manual credentials can read media files. Library management stays on this phone.','shield')}</div>`,bottom('Done','back','check'))}
function editView(){const original=currentTitle();if(!original)return missing();const t={...original,...(route.editDraft||{})};return screen(`${topbar('Edit '+(t.type==='SERIES'?'series':'movie')+' details')}<div class="row" style="margin:15px 0 22px"><div class="mini" style="width:57px">${poster(t)}</div><div><h3>${esc(t.title)}</h3><p>TMDB ${t.tmdbId}</p><button class="link" style="margin-top:9px" ${act('refresh-title')}>Refresh from TMDB</button></div></div><div class="form-width">${field('Title','edit-title',t.title,'text','required maxlength="500"')}<div class="row" style="gap:14px"><div style="flex:1">${field('Release year','edit-year',fmtDate(t.releaseDate)==='Year unknown'?'':fmtDate(t.releaseDate),'number','min="1800" max="2200"')}</div><div style="flex:1">${field('Runtime (min)','edit-runtime',t.runtime||0,'number','min="0" max="10000"')}</div></div><label class="label" for="edit-overview">Overview</label><textarea class="input textarea" id="edit-overview" maxlength="8000">${esc(t.overview||'')}</textarea><span class="label">Genres</span><div class="chiprow" style="flex-wrap:wrap">${(t.genres||[]).map(g=>`<span class="chip">${esc(g.name)}</span>`).join('')}</div><div class="section"><h3>Media folder</h3></div><p>${esc(t.folderName||'No folder linked')}</p><button class="link topmargin" data-action="link-folder">${t.hasFolder?'Change folder':'Add folder'}</button><div class="line"></div><button class="link bad" ${act('remove-title')}>Remove from library</button><div class="hint">Original files will be kept on your phone.</div></div>`,bottom('Save changes','save-title','check'))}
function errorView(){const w=state.workflow,t=route.view==='folder-error'?currentTitle():w.metadata,folder=route.view==='folder-error'||w.error?.toLowerCase().includes('folder')||w.error?.toLowerCase().includes('permission');return screen(`${topbar(folder?'Folder unavailable':'Couldn’t complete this step')}<div class="center" style="padding-top:25px"><div class="bigicon" style="background:#df827712;color:#e6a096;border-color:#df827730">${ic(folder?'folder-x':'cloud-alert')}</div><h1>${folder?'We can’t read this folder':'Please try again'}</h1><p>${esc(route.view==='folder-error'?'The folder may have moved, or Android needs you to allow access again.':w.error||'The operation could not be completed.')}</p></div>${t?`<div class="panel quiet" style="margin-top:30px"><div class="row"><div class="mini" style="width:48px">${poster(t)}</div><div><h3>${esc(t.title)}</h3><p>${esc(t.folderName||w.folderName||'TMDB '+t.tmdbId)}</p><div class="sub bad">${folder?'Folder access lost':'No files were removed'}</div></div></div></div>`:''}<div class="topmargin">${alertBox(folder?'Your library details are safe. Choose the folder again to restore access to its files.':'Check your network and TMDB settings, then try again.')}</div>`,bottom(folder?'Choose folder again':t?'Back to title preview':'Try another TMDB ID',folder?'relink':t?'retry-preview':'add',folder?'folder-open':'arrow-left'))}
function loginView(){return screen(`<div class="login-content"><div class="brandrow"><div class="brand">Sibi<span class="gold">TV</span></div></div><div class="center"><div class="bigicon">${ic('key-round')}</div><h1>Welcome back</h1><p>Enter the shared 4-digit PIN shown in the phone app’s Connection security settings.</p></div><form id="login-form">${field('Access PIN','login-password','','password','data-pin="true" required inputmode="numeric" pattern="[0-9]{4}" minlength="4" maxlength="4" autocomplete="current-password"')}<div class="topmargin"><button type="submit" class="btn">Connect ${ic('arrow-right')}</button></div></form></div>`,'')}
function missing(){return screen(`${topbar('Library')} ${emptyBlock('Title unavailable','This item may have been removed from the library.')}${button('Back to library','library-home','arrow-left')}`)}
let previewObserver;
const revealedTmdbResults=new WeakSet();
function animateDetails(content,animateBackdrop=true,pendingOnly=false){
 previewObserver?.disconnect();
 const preview=content?.querySelector('.tmdb-preview-content,.library-detail-content,#library-grid,.season-content,.tmdb-table');
 if(!preview||route.reordering||matchMedia('(prefers-reduced-motion: reduce)').matches)return;
 const isTmdbResults=preview.matches('.tmdb-table');
 const isLibraryGrid=isTmdbResults||preview.matches('#library-grid,.season-content')||route.section==='cast';
 const initialScrollTop=content.scrollTop;
 const reveal=(element,delay=0)=>element.animate(
  [{opacity:0,transform:isTmdbResults?(content.scrollTop>initialScrollTop?'translateY(32px)':'translateY(-14px)'):'translateY(20px)'},{opacity:1,transform:'translateY(0)'}],
  {duration:isTmdbResults?460:isLibraryGrid?650:940,delay,easing:'cubic-bezier(.2,.75,.25,1)',fill:'backwards'}
 );
 const observer=new IntersectionObserver(entries=>{
  if(previewObserver!==observer)return;
  let delay=0;
  for(const entry of entries){
   if(!entry.isIntersecting||(isLibraryGrid&&!isTmdbResults&&entry.intersectionRatio<.12))continue;
   observer.unobserve(entry.target);
   if(isTmdbResults)revealedTmdbResults.add(tmdbRows.get(entry.target));
   reveal(entry.target,delay);
   entry.target.classList.remove('library-card-pending');
   delay=Math.min(delay+(isTmdbResults?40:100),400);
  }
 },{root:content,rootMargin:isLibraryGrid?'0px':'160px 0px',threshold:isLibraryGrid&&!isTmdbResults ? .12 : 0});
 previewObserver=observer;
 const tmdbRows=new Map();
 if(isTmdbResults){
  preview.querySelectorAll('.tmdb-row').forEach((row,index)=>{
   const result=tmdbSearch.results[index];
   if(revealedTmdbResults.has(result))return;
   tmdbRows.set(row,result);
   row.classList.add('library-card-pending');
   observer.observe(row);
  });
 }
 preview.querySelectorAll(':scope > .episode, :scope > .file, :scope > .media-card, :scope > p, :scope > h3, dl > div, .tmdb-people article, .detail-tab-panel > p, .detail-tab-panel > dl > div, .detail-tab-panel > .season, .detail-tab-panel > .file, .detail-tab-panel .castrow, .detail-tab-panel > .kv, .detail-tab-panel > .section, .detail-tab-panel > .panel, .detail-tab-panel > .topmargin, .detail-gallery-photo').forEach(element=>{
  if(pendingOnly&&!element.classList.contains('library-card-pending'))return;
  if(isLibraryGrid)element.classList.add('library-card-pending');
  observer.observe(element);
 });
 const backdrop=preview.querySelector('.tmdb-preview-art img,.smallhero .mini img');
 if(backdrop&&animateBackdrop){
  const revealImage=()=>backdrop.animate(
   [{opacity:0,transform:'scale(1.035)'},{opacity:1,transform:'scale(1)'}],
   {duration:780,easing:'ease-out'}
  );
  if(backdrop.complete&&backdrop.naturalWidth)revealImage();
  else backdrop.addEventListener('load',revealImage,{once:true});
 }
}
let renderedView;
function saveRoute(){try{localStorage.setItem('sibitv-route',JSON.stringify({...route,reordering:undefined}));}catch{}}
function render(preserve=false){const entering=renderedView!==route.view;renderedView=route.view;if(route.view==='review'){selectedFiles=new Set([...selectedFiles].filter(i=>Number.isInteger(i)&&i>=0&&i<(state.workflow.files||[]).length));route.reviewScanId=reviewIdentity(state.workflow);route.reviewFiles=[...selectedFiles].map(i=>(state.workflow.files||[])[i]?.uri||(state.workflow.files||[])[i]?.name);}saveRoute();const old=root.querySelector('.content')?.scrollTop||0;const views={library:libraryView,tmdb:tmdbView,'tmdb-preview':tmdbPreviewView,details:detailsView,files:filesView,episodes:episodeView,cast:castView,add:addView,preview:previewView,folder:folderView,loading:progressView,scanning:progressView,importing:progressView,review:reviewView,match:matchView,success:successView,server:serverView,connect:connectView,settings:settingsView,security:securityView,edit:editView,workflowError:errorView,'folder-error':errorView,login:loginView};root.innerHTML=(views[route.view]||libraryView)();const content=root.querySelector('.content');if(content?.firstElementChild?.classList.contains('brandrow')){const header=document.createElement('header');header.className='sticky-header';const parts=[];let part=content.firstElementChild;while(part&&(part.matches('.brandrow,.heading')||['library','tmdb'].includes(route.view)&&part.matches('.search,.tabs,.tmdb-controls'))){parts.push(part);part=part.nextElementSibling;}content.prepend(header);parts.forEach(part=>header.append(part));}icons();if(preserve)root.querySelector('.content').scrollTop=old;animateDetails(content);
 if(entering&&['server','settings','tmdb'].includes(route.view)&&!matchMedia('(prefers-reduced-motion: reduce)').matches){
  const viewportBottom=content.getBoundingClientRect().bottom;
  const visibleItems=[...content.children].filter(item=>
   !item.classList.contains('sticky-header')&&item.getBoundingClientRect().top<viewportBottom
  );
  visibleItems.forEach((item,index)=>{
   item.animate(
    [{opacity:0,transform:'translateY(-22px)'},{opacity:1,transform:'translateY(0)'}],
    {duration:110,delay:index*40,easing:'cubic-bezier(.22,.72,.3,1)',fill:'backwards'}
   );
  });
 }
}
const preparedCinemaImages=new WeakSet();
function revealCinemaHeaderImages(){
 root.querySelectorAll('.cinema-header-image').forEach(image=>{
  if(preparedCinemaImages.has(image))return;
  preparedCinemaImages.add(image);
  const reveal=async()=>{
   if(!image.naturalWidth)return;
   try{await image.decode();}catch{return}
   if(image.isConnected)image.classList.add('is-decoded');
  };
  if(image.complete)void reveal();
  else image.addEventListener('load',reveal,{once:true});
 });
}
function icons(){revealCinemaHeaderImages();window.SibiUI?.enhanceForms();window.SibiUI?.enhancePINs();window.SibiUI?.enhanceSelects();window.SibiUI?.enhancePlayers();lucide.createIcons({attrs:{'stroke-width':1.8}});document.querySelectorAll('img[data-fallbacks]').forEach(img=>{img.onerror=()=>{let urls=[];try{urls=JSON.parse(img.dataset.fallbacks);}catch{}const next=urls.shift();img.dataset.fallbacks=JSON.stringify(urls);if(next)img.src=next;else{img.onerror=null;img.style.visibility='hidden';}};});}
function showModal(html){modal.innerHTML=html;icons();modal.showModal();}
function showConfirm(title,text,action,label='Confirm',attrs=''){showModal(`<h2>${esc(title)}</h2><p>${esc(text)}</p>${button(label,action,'check',false,attrs)}<button class="btn text" data-action="close-modal">Cancel</button>`)}
function filesMenu(f){const t=currentTitle();if(!t)return;const subtitles=(t.files||[]).filter(x=>video(x));showModal(`<h2 style="overflow-wrap:anywhere">${esc(f.filename)}</h2><p>${esc(fileMeta(f,t))}</p>${video(f)?`<div class="topmargin">${button('Preview file','preview-file','play',false,attr('file',f.id))}</div>${t.type==='SERIES'?button('Match episode','match-file','link',true,attr('file',f.id)):''}`:`<label class="label" for="subtitle-video">Link subtitle to a video</label><select id="subtitle-video" class="input"><option value="">Unassigned</option>${subtitles.map(v=>`<option value="${esc(v.id)}" ${v.id===f.subtitleFor?'selected':''}>${esc(v.filename)}</option>`).join('')}</select>${button('Save subtitle link','save-subtitle','check',false,attr('file',f.id))}`}<div class="topmargin">${kv('File size',bytes(f.size))}${kv('File type',f.mime)}${f.info?.duration?kv('Duration',Math.round(f.info.duration/60000)+' min'):''}${f.info?.width?kv('Resolution',f.info.width+' × '+f.info.height):''}</div><button class="btn text" data-action="close-modal">Close</button>`)}
async function ensureSeason(){const t=currentTitle();if(!t)return;const season=route.view==='match'?(route.matchSeason??currentFile()?.season??1):route.season,key=t.id+':'+season;if((t.seasonDetails||[]).some(item=>item.season_number===season)||seasonCache.has(key)||seasonLoading.has(key))return;seasonLoading.add(key);try{const s=await api('/api/admin/season',{id:t.id,season});seasonCache.set(key,s);if(currentTitle()?.id===t.id&&['episodes','match'].includes(route.view))render(true)}catch(e){route.seasonError=e.message;if(['episodes','match'].includes(route.view))render(true)}finally{seasonLoading.delete(key)}}
async function withWorking(fn){if(working)return;working=true;document.querySelectorAll('button').forEach(b=>b.disabled=true);try{await fn()}catch(e){showToast(e.message)}finally{working=false;document.querySelectorAll('button').forEach(b=>b.disabled=false);}}
async function pickFolder(){if(native){await api('/native/folder',{});return;}const {folders}=await api('/api/admin/folders');showModal(`<h2>Choose a folder</h2><p>New folder permissions must be granted on the phone. Previously approved folders are available below.</p><div class="menulist">${folders.map(f=>`<button ${act('existing-folder',attr('uri',f.uri))}>${ic('folder-open')}${esc(f.name)}</button>`).join('')}</div><button class="btn text" data-action="close-modal">Close</button>`)}
async function action(name,el){switch(name){
case 'tab':historyStack=[];search='';filter='all';sort='manual';route={view:el.dataset.tab==='Server'?'server':el.dataset.tab==='Settings'?'settings':el.dataset.tab==='TMDB'?'tmdb':'library',tab:el.dataset.tab};if(route.view==='tmdb'){route.tmdbQuery=tmdbSearch.query;route.tmdbType=tmdbSearch.type;}{
 const nextRoute=route;
 if(route.view==='library')loadingLibraryRoute=route;
 render();
 try{await refresh(false);}
 finally{
  if(loadingLibraryRoute===nextRoute)loadingLibraryRoute=null;
  if(route===nextRoute){
   if(['server','settings','tmdb'].includes(nextRoute.view)){
    const animations=root.querySelector('.content').getAnimations({subtree:true});
    await Promise.allSettled(animations.map(animation=>animation.finished));
   }
   if(route===nextRoute)render();
  }
 }
}break;
case 'back':window.appBack();break;
case 'close-modal':modal.close();break;
case 'open-tmdb':go('tmdb',{tab:'TMDB',tmdbQuery:tmdbSearch.query,tmdbType:tmdbSearch.type});break;
case 'tmdb-search':await performTmdbSearch(document.querySelector('#tmdb-query')?.value||route.tmdbQuery||'',route.tmdbType||'ALL');break;
case 'tmdb-filter':{const q=document.querySelector('#tmdb-query')?.value||route.tmdbQuery||'';route.tmdbType=el.dataset.value;route.tmdbQuery=q;if(q.trim())await performTmdbSearch(q,el.dataset.value);else render();break;}
case 'tmdb-more':if(!tmdbSearch.loading)await performTmdbSearch(tmdbSearch.query,tmdbSearch.type,tmdbSearch.page+1);break;
case 'tmdb-preview':await showTmdbPreview(Number(el.dataset.id),el.dataset.type);break;
case 'tmdb-result':if(state.workflow.busy){showToast('Finish or cancel the current operation before adding another title.');break;}if(modal.open)modal.close();await withWorking(async()=>{historyStack.push({...route});clearScanSelection();state.workflow=await api('/api/admin/tmdb',{tmdbId:Number(el.dataset.id),type:el.dataset.type,addDirectly:true});syncFlow(true)});break;
case 'add':if(state.workflow.busy){syncFlow(true);break}go('add',{type:route.tab==='Series'?'SERIES':'MOVIE'});break;
case 'type':route.tmdbId=document.querySelector('#tmdb-id')?.value;route.type=el.dataset.value;render();break;
case 'title':if(route.reordering)break;closeTitleOrderMenu();if(el===ignoreTitleClick){ignoreTitleClick=null;break;}if(modal.open)modal.close();go('details',{id:el.dataset.id});break;
case 'toggle-library-search':route.showLibrarySearch=!route.showLibrarySearch;if(!route.showLibrarySearch)search='';render();if(route.showLibrarySearch)document.querySelector('#search')?.focus();break;
case 'filter':filter=el.dataset.value;render();break;
case 'library-menu':
case 'library-search-sort':{
 const menu=document.createElement('div');
 menu.className='title-order-menu library-options-menu';
 menu.innerHTML=`
  <button type="button" ${act('filters')}>${ic('arrow-down-up')} Sort library</button>
  ${orderedLibraryTitles().length>1?`<button type="button" ${act('edit-grid-order')}>${ic('list-ordered')} Reorder library</button>`:''}
  <button type="button" ${act('watch')}>${ic('play')} Watch library</button>`;
 const backdrop=document.createElement('div');
 backdrop.className='title-order-backdrop library-options-backdrop';
 backdrop.addEventListener('click',closeTitleOrderMenu);
 menu.addEventListener('click',event=>{if(!event.target.closest('[data-action=filters]'))closeTitleOrderMenu();});
 root.append(backdrop,menu);
 const bounds=el.getBoundingClientRect();
 menu.style.left=Math.max(8,Math.min(bounds.right-menu.offsetWidth,innerWidth-menu.offsetWidth-8))+'px';
 menu.style.top=bounds.bottom+6+'px';
 icons();
 if(name==='library-search-sort')await action('filters',menu.querySelector('[data-action=filters]'));
 break;
}
case 'filters':{
 const options=`<div class="menulist">${[['manual','Manual order'],['year-asc','Release year · Oldest first'],['year-desc','Release year · Newest first'],['added-asc','Date added · Oldest first'],['added-desc','Date added · Newest first'],['name','Title A–Z'],['rating','TMDB rating']].map(([value,label])=>`<button ${act('sort',attr('value',value))}>${ic(value===sort?'check':'minus')}${label}</button>`).join('')}</div>`;
 const menu=el.closest('.library-options-menu');
 if(menu){
  const right=menu.getBoundingClientRect().right;
  menu.style.left='auto';
  menu.style.right=Math.max(8,innerWidth-right)+'px';
  menu.innerHTML=options;
  menu.style.maxHeight=Math.max(44,innerHeight-menu.getBoundingClientRect().top-8)+'px';
  icons();
 }else{
  showModal(`<h2>Sort your library</h2>${options}<button class="btn text" ${act('close-modal')}>Close</button>`);
 }
 break;
}
case 'edit-grid-order':
 if(modal.open)modal.close();
 libraryOrderDraft=orderedLibraryTitles();
 filter='all';sort='manual';search='';
 await transitionGridControls(true);break;
case 'cancel-grid-order':await transitionGridControls(false);break;
case 'close-title-order-menu':closeTitleOrderMenu();break;
case 'library-title-watched':
 await withWorking(async()=>{
  const result=await api('/api/admin/title-watched',{id:el.dataset.id,watched:el.dataset.watched==='true'});
  state.titles=result.titles;
  closeTitleOrderMenu();
  const title=titleById(el.dataset.id);
  const card=root.querySelector(`#library-grid .media-card[data-id="${CSS.escape(el.dataset.id)}"] .poster-viewing-status`);
  if(title&&card)card.innerHTML=posterViewingStatus(title);
 });
 break;
case 'library-title-first':{
 closeTitleOrderMenu();
 const titles=orderedLibraryTitles();
 const index=titles.findIndex(title=>title.id===el.dataset.id);
 if(index>=0)await withWorking(()=>saveLibraryOrder([...titles.splice(index,1),...titles]));
 break;
}
case 'save-library-order':await withWorking(()=>saveLibraryOrder(libraryOrderDraft));break;
case 'sort':sort=el.dataset.value;if(filter==='recent')filter='all';modal.close();render();break;
case 'detail-tab':if(route.section!==el.dataset.value)selectDetailTab(el.dataset.value);break;
case 'detail-image-filter':if(route.imageFilter!==el.dataset.value){route.imageFilter=el.dataset.value;selectDetailTab('images')}break;
case 'retry-detail-images':libraryArtwork.delete(route.id);selectDetailTab('images');break;
case 'gallery-open':galleryImages=[...el.closest('.detail-gallery').querySelectorAll('[data-action=gallery-open]')].map(item=>({src:item.dataset.src,label:item.querySelector('img').alt}));galleryIndex=galleryImages.findIndex(photo=>photo.src===el.dataset.src);renderGallery();break;
case 'file-filter':fileFilter=el.dataset.value;if(route.view==='details')selectDetailTab('files');else render();break;
case 'cast-tab':if(route.view==='details'){route.creditKind=el.dataset.value;selectDetailTab('cast')}else{route.section=el.dataset.value;render()}break;
case 'episode-tab':route.section=el.dataset.value;render();break;
case 'season':go('episodes',{id:route.id,season:Number(el.dataset.season)});break;
case 'file':{const f=(currentTitle()?.files||[]).find(f=>f.id===el.dataset.file);if(!f)return;if(video(f)&&currentTitle().type==='SERIES')go('match',{id:route.id,fileId:f.id});else filesMenu(f);break}
case 'match-file':modal.close();go('match',{id:route.id,fileId:el.dataset.file});break;
case 'unlinked-episode':showToast('No file is linked. Use Files to match a video or rescan the folder.');break;
case 'retry-season':route.seasonError='';await ensureSeason();break;
case 'find-title':{const id=Number(document.querySelector('#tmdb-id').value);if(!Number.isSafeInteger(id)||id<1){document.querySelector('#tmdb-id').focus();showToast('Enter a valid numeric TMDB ID.');break}route.tmdbId=id;clearScanSelection();await withWorking(async()=>{state.workflow=await api('/api/admin/tmdb',{tmdbId:id,type:route.type||'MOVIE'});syncFlow(true)});break}
case 'save-title-only':await withWorking(async()=>{state.workflow=await api('/api/admin/save-title',{});await refresh(false);syncFlow(true)});break;
case 'link-folder':clearScanSelection();await withWorking(async()=>{if(modal.open)modal.close();state.workflow=await api('/api/admin/link-folder',{id:route.id});go('folder',{},false)});break;
case 'save-folder':await withWorking(async()=>{const id=state.workflow.editingId;await api('/api/admin/save-folder',{});await refresh(false);go('details',{id},true);showToast('Folder saved. You can scan it from Files or the title menu.');});break;
case 'confirm-title':go('folder');break;
case 'pick-folder':await pickFolder();break;
case 'existing-folder':await withWorking(async()=>{const workflow=await api('/api/admin/folder',{uri:el.dataset.uri});modal.close();await finishFolderSelection(workflow)});break;
case 'scan':await withWorking(scanSelectedFolder);break;
case 'select-all':{const files=state.workflow.files||[];selectedFiles=selectedFiles.size===files.length?new Set():new Set(files.map((f,i)=>i));render(true);break}
case 'import':await withWorking(async()=>{state.workflow=await api('/api/admin/import',{selected:[...selectedFiles],scanId:state.workflow.scanId});syncFlow(true)});break;
case 'cancel-work':clearScanSelection();modal.close();state.workflow=await api('/api/admin/cancel',{});syncFlow(true);break;
case 'finish-import':historyStack=[];route={view:'library',tab:state.workflow.type==='SERIES'?'Series':'Movies'};await refresh();break;
case 'retry-preview':go('preview',{},true);break;
case 'relink':if(route.view==='folder-error'){await api('/api/admin/rescan',{id:route.id});state.workflow=await api('/api/admin/workflow');if(state.workflow.busy){await api('/api/admin/cancel',{});state.workflow=await api('/api/admin/workflow')}}go('folder',{},true);await pickFolder();break;
case 'edit':go('edit',{id:route.id});break;
case 'save-title':await withWorking(async()=>{const title=document.querySelector('#edit-title').value.trim(),year=document.querySelector('#edit-year').value,runtime=Number(document.querySelector('#edit-runtime').value);if(!title)throw Error('Title is required.');if(year&&!/^\d{4}$/.test(year))throw Error('Enter a four-digit release year.');const t=currentTitle(),releaseDate=year?(t.releaseDate?.length===10?year+t.releaseDate.slice(4):year):'';await api('/api/admin/title',{id:route.id,title,releaseDate,runtime,overview:document.querySelector('#edit-overview').value});await refresh(false);go('details',{id:route.id},true);showToast('Details saved.');});break;
case 'read-overview':showModal(`<h2>${esc((route.view==='preview'?state.workflow.metadata:currentTitle())?.title||'Overview')}</h2><p>${esc((route.view==='preview'?state.workflow.metadata:currentTitle())?.overview||'No overview available.')}</p><button class="btn text" data-action="close-modal">Close</button>`);break;
case 'title-menu':showModal(`<h2>${esc(currentTitle()?.title)}</h2><div class="menulist"><button data-action="edit-menu">${ic('pencil')}Edit details</button><button data-action="refresh-title">${ic('refresh-cw')}Refresh from TMDB</button><button data-action="link-folder">${ic('folder-open')}${currentTitle()?.hasFolder?'Change folder':'Add folder'}</button><button data-action="rescan">${ic('scan-line')}Rescan folder</button><button class="bad" data-action="remove-title">${ic('trash-2')}Remove from library</button></div><button class="btn text" data-action="close-modal">Close</button>`);break;
case 'edit-menu':modal.close();go('edit',{id:route.id});break;
case 'remove-title':{
 const t=titleById(el.dataset.id||route.id);
 if(!t)break;
 closeTitleOrderMenu();
 showConfirm('Remove from library?','Remove '+t.title+' from the library? Original files will be kept.','confirm-remove','Remove title',attr('id',t.id));
 break;
}
case 'confirm-remove':await withWorking(async()=>{
 const id=el.dataset.id;
 if(!id)return;
 await api('/api/admin/remove',{id});
 modal.close();
 if(route.id===id){
  historyStack=[];
  route={view:'library',tab:route.tab};
 }
 await refresh();
 showToast('Removed from library. Original files kept.');
});break;
case 'refresh-title':await withWorking(async()=>{showToast('Refreshing details from TMDB…');await api('/api/admin/refresh',{id:route.id});seasonCache.clear();await refresh(false);if(modal.open)modal.close();render(true);showToast('TMDB details refreshed.');});break;
case 'rescan':clearScanSelection();await withWorking(async()=>{if(modal.open)modal.close();state.workflow=await api('/api/admin/rescan',{id:route.id});syncFlow(true)});break;
case 'save-match':await withWorking(async()=>{const season=Number(document.querySelector('#match-season').value),episode=Number(document.querySelector('#match-episode').value);if(!Number.isInteger(episode)||episode<1)throw Error('Choose an episode from TMDB.');await api('/api/admin/match',{id:route.fileId,season,episode,matched:true});await refresh(false);showToast('Episode match saved.');window.appBack();});break;
case 'save-subtitle':await withWorking(async()=>{await api('/api/admin/match',{id:el.dataset.file,subtitleFor:document.querySelector('#subtitle-video').value});await refresh(false);modal.close();render(true);showToast('Subtitle link saved.');});break;
case 'preview-file':await withWorking(async()=>{const available=await api('/api/admin/folder/check',{id:route.id});if(!available.available){modal.close();go('folder-error',{id:route.id});return}if(!native&&!state.server.running)throw Error('Start sharing on the phone first.');const f=currentTitle().files.find(f=>f.id===el.dataset.file);showModal(`<div class="playing"><video src="${esc(f.streamPath)}" playsinline preload="metadata"></video></div><button class="btn text" data-action="close-modal">Close</button>`);});break;
case 'connect':go('connect',{tab:'Server'});break;
case 'server-home':historyStack=[];route={view:'server',tab:'Server'};render();break;
case 'library-home':historyStack=[];route={view:'library',tab:route.tab};render();break;
case 'toggle-server':await withWorking(async()=>{await api(native?'/native/server':'/api/admin/server',{start:!state.server.running});if(!native){showToast('Server stopped. Restart it on the phone.');return}await new Promise(r=>setTimeout(r,450));await refresh(false);if(route.view==='connect')await loadCode();render(true)});break;
case 'copy-address':if(!state.server.address)throw Error('Connect this phone to a local network first.');await copy('http://'+state.server.address+':'+state.server.port);break;
case 'watch':if(modal.open)modal.close();if(native)await api('/native/watch',{});else location.href='/watch';break;
case 'security':go('security',{tab:'Settings'});break;
case 'reveal-password':if(!secrets)secrets=await api('/api/admin/security');reveal=!reveal;render(true);break;
case 'copy-password':if(!secrets)secrets=await api('/api/admin/security');await copy(secrets.adminPassword);break;
case 'reset-tv-password':await api('/api/admin/tv-password',{});secrets=null;modal.close();reveal=false;if(!native)route={view:'login'};render(true);showToast('Access PIN changed for Watch and admin.');break;
case 'manual-credentials':if(!secrets)secrets=await api('/api/admin/security');showModal(`<h2>Manual TV connection</h2><p>Use these credentials only on a TV you trust.</p>${kv('Username','tv')}<div class="input topmargin pin-digits">${esc(secrets.tvPassword)}</div>${button('Copy TV PIN','copy-tv-password','copy')}${button('Generate 4-digit PIN','reset-tv-password','refresh-cw',true)}<p class="hint">Changes the PIN for manual clients. Approved TVs stay connected.</p><button class="btn text" data-action="close-modal">Close</button>`);break;
case 'copy-tv-password':await copy(secrets.tvPassword);break;
case 'change-password':showModal(`<h2>Change access PIN</h2><p>This PIN opens Watch and web admin. Existing browser sessions will be signed out.</p>${field('New PIN','new-password','','password','data-pin="true" required inputmode="numeric" pattern="[0-9]{4}" minlength="4" maxlength="4" autocomplete="new-password" placeholder="4 digits"')}${button('Save PIN','save-password','check')}<button class="btn text" data-action="close-modal">Cancel</button>`);break;
case 'save-password':await withWorking(async()=>{await api('/api/admin/password',{password:document.querySelector('#new-password').value});secrets=null;reveal=false;modal.close();if(!native)route={view:'login'};render(true);showToast('Access PIN changed for Watch and admin.');});break;
case 'remove-device':showConfirm('Disconnect this TV?','The device will need a new connection code to access the library.','confirm-remove-device','Disconnect',attr('id',el.dataset.id));break;
case 'confirm-remove-device':await api('/api/admin/device',{id:el.dataset.id});modal.close();await refresh();showToast('TV disconnected.');break;
case 'approve':case 'deny':await api('/api/admin/approve',{id:el.dataset.id,approve:name==='approve'});await refresh();if(route.view==='connect')await loadCode();showToast(name==='approve'?'TV approved.':'Connection denied.');break;
case 'tmdb-settings':showModal(`<h2>TMDB settings</h2><p>English metadata and original artwork.</p><label class="label" for="tmdb-mode">Connection</label><select class="input" id="tmdb-mode">${[['auto','Automatic · proxy, then direct'],['proxy','Previous TMDB proxy'],['direct','Direct TMDB']].map(([v,l])=>`<option value="${v}" ${state.settings.tmdbMode===v?'selected':''}>${l}</option>`).join('')}</select>${field('API key','tmdb-key','','password','autocomplete="off" placeholder="'+(state.settings.tmdbConfigured?'Configured · leave blank to keep':'Enter your TMDB API key')+'"')}${button('Save settings','save-tmdb','check')}<button class="btn text" data-action="close-modal">Cancel</button>`);break;
case 'save-tmdb':{const value={tmdbMode:document.querySelector('#tmdb-mode').value},key=document.querySelector('#tmdb-key').value.trim();if(key)value.tmdbKey=key;await api('/api/admin/settings',value);modal.close();await refresh();showToast('TMDB settings saved.');break}
case 'about':showModal(`<div class="brand">Sibi<span class="gold">TV</span></div><h2 class="topmargin">Android Admin</h2><p>Version ${esc(state.settings.version)}<br>Your phone is the source for your personal library.</p><div class="line"></div><p>Metadata and artwork provided by TMDB. This app is not endorsed or certified by TMDB.</p><p class="topmargin">Icons by Lucide · ISC license.</p><button class="btn text" data-action="close-modal">Close</button>`);break;
}}
async function copy(text){if(native)await api('/native/copy',{text});else if(navigator.clipboard&&window.isSecureContext)await navigator.clipboard.writeText(text);else{showModal(`<h2>Copy text</h2><p>Select and copy the value below.</p><textarea class="input topmargin" readonly>${esc(text)}</textarea><button class="btn text" data-action="close-modal">Close</button>`);return}showToast('Copied.');}
document.addEventListener('click',e=>{const el=e.target.closest('[data-action]');if(!el||el.disabled)return;Promise.resolve(action(el.dataset.action,el)).catch(e=>showToast(e.message));});
document.addEventListener('change',async e=>{try{if(e.target.matches('[data-setting]')){const key=e.target.dataset.setting;await api('/api/admin/settings',{[key]:e.target.checked});state.settings=await api('/api/admin/state').then(s=>s.settings);return}if(e.target.matches('[data-file-index]')){const i=Number(e.target.dataset.fileIndex);if(e.target.checked)selectedFiles.add(i);else selectedFiles.delete(i);render(true);return}if(e.target.id==='match-season'){route.matchSeason=Number(e.target.value);route.matchEpisode=null;route.seasonError='';render(true);await ensureSeason();const s=seasonCache.get(route.id+':'+route.matchSeason);if(s?.episodes?.length){route.matchEpisode=s.episodes[0].episode_number;render(true)}return}if(e.target.id==='match-episode'){route.matchEpisode=Number(e.target.value);render(true)}}catch(err){showToast(err.message)}});
document.addEventListener('input',e=>{if(e.target.id==='tmdb-query'){route.tmdbQuery=e.target.value;try{localStorage.setItem('sibitv-route',JSON.stringify(route));}catch{}}if(route.view==='add'&&e.target.id==='tmdb-id'){route.tmdbId=e.target.value;try{localStorage.setItem('sibitv-route',JSON.stringify(route));}catch{}}if(route.view==='edit'&&e.target.id?.startsWith('edit-')){route.editDraft={title:document.querySelector('#edit-title').value,releaseDate:document.querySelector('#edit-year').value,runtime:document.querySelector('#edit-runtime').value,overview:document.querySelector('#edit-overview').value};try{localStorage.setItem('sibitv-route',JSON.stringify(route));}catch{}}if(e.target.id==='search'){search=e.target.value;const t=state.titles.filter(t=>t.type===(route.tab==='Series'?'SERIES':'MOVIE')&&t.title.toLowerCase().includes(search.toLowerCase())&&(filter!=='unmatched'||t.files.some(f=>video(f)&&!f.matched)));t.sort((a,b)=>sort==='name'?a.title.localeCompare(b.title):sort==='year'?fmtDate(b.releaseDate).localeCompare(fmtDate(a.releaseDate)):sort==='rating'?(b.rating||0)-(a.rating||0):(b.addedAt||0)-(a.addedAt||0));document.querySelector('#library-grid').innerHTML=cards(t,route.tab==='Series'?'SERIES':'MOVIE')||'<p class="sub">No matching titles.</p>';icons();}});
document.addEventListener('submit',e=>{e.preventDefault();if(e.target.id==='tmdb-search-form'){performTmdbSearch(document.querySelector('#tmdb-query').value,route.tmdbType||'ALL');return;}if(e.target.id==='login-form')withWorking(async()=>{await api('/auth/login',{password:document.querySelector('#login-password').value});route={view:'library',tab:'Movies'};await refresh();});});
modal.addEventListener('close',()=>{const video=modal.querySelector('video');if(video){video.pause();video.removeAttribute('src');video.load();}});
setInterval(()=>{const el=document.querySelector('#code-expiry');if(el){el.textContent=expiry();if(code&&Date.now()>=code.expiresAt){code=null;loadCode();}}},1000);
async function start(){try{await refresh(false);if(route.view==='login')route={view:'library',tab:'Movies'};if(route.view==='review'&&Array.isArray(route.reviewFiles)&&route.reviewScanId===reviewIdentity(state.workflow)){const files=state.workflow.files||[];selectedFiles=new Set(files.map((f,i)=>route.reviewFiles.includes(f.uri||f.name)?i:-1).filter(i=>i>=0));selectionScanId=reviewIdentity(state.workflow);}if(state.workflow.busy)syncFlow(true);else if(['loading','preview','folder','scanning','review','importing','success','workflowError'].includes(route.view)&&state.workflow.stage){syncFlow(false);}else render();if(route.view==='tmdb'&&route.tmdbQuery)performTmdbSearch(route.tmdbQuery,route.tmdbType||'ALL');if(route.view==='connect')loadCode();if(['episodes','match'].includes(route.view))ensureSeason();}catch(e){if(route.view!=='login'){root.innerHTML=screen(`${brand()}<div class="center"><div class="bigicon">${ic('cloud-off')}</div><h1>Can’t reach the phone</h1><p>${esc(e.message)}</p><div class="topmargin">${button('Try again','reload','rotate-cw')}</div></div>`,'');icons();}}}
document.addEventListener('click',e=>{if(e.target.closest('[data-action="reload"]'))start()});
start();if(!native)setInterval(()=>window.serverTick(),5000);
