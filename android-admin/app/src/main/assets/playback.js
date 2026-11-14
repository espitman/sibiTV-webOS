(function(scope){'use strict';
const defaults={subtitleMode:'auto',subtitleLanguage:'fa',audioLanguage:'',autoplayNext:true};
function language(value){const text=String(value||'').toLowerCase();const code=text.split('-')[0];if(['und','zxx',''].includes(code))return '';if(['fa','fas','per'].includes(code)||/persian|farsi|فارسی|\b(fa|fas|per)\b/.test(text))return 'fa';if(['en','eng'].includes(code)||/english|\beng\b/.test(text))return 'en';if(['ar','ara'].includes(code)||/arabic/.test(text))return 'ar';return /^[a-z]{2,3}$/.test(code)?code:''}
function prefs(value={}){return {subtitleMode:value.subtitleMode==='off'?'off':'auto',subtitleLanguage:language(value.subtitleLanguage)||'fa',audioLanguage:language(value.audioLanguage),autoplayNext:value.autoplayNext!==false}}
function chooseSubtitle(embedded,external,pref){if(pref.subtitleMode==='off')return '';const candidates=[...embedded.filter(t=>t.supported).map(t=>({...t,key:'mkv:'+t.id})),...external.map(t=>({...t,key:'file:'+t.id}))];const match=t=>(language(t.language)||language(t.label)||language(t.filename))===pref.subtitleLanguage;return (candidates.find(t=>match(t)&&!t.forced)||candidates.find(match)||candidates.find(t=>t.default&&!t.forced)||candidates.find(t=>!t.forced)||candidates[0])?.key||''}
function nextEpisode(files,current){return files.filter(f=>Number(f.season)>Number(current.season)||Number(f.season)===Number(current.season)&&Number(f.episode)>Number(current.episode)).sort((a,b)=>Number(a.season)-Number(b.season)||Number(a.episode)-Number(b.episode)||Number(!!a.watched)-Number(!!b.watched))[0]}
function delay(value){return Math.max(-60,Math.min(60,Math.round((Number(value)||0)*2)/2))}
function time(videoTime,offset){return videoTime-delay(offset)}
const api={defaults,prefs,language,chooseSubtitle,nextEpisode,delay,time};scope.SibiPlayback=api;if(typeof module!=='undefined')module.exports=api;
})(typeof window!=='undefined'?window:globalThis);
