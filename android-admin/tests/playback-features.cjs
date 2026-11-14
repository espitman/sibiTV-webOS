const assert=require('assert'),p=require('../app/src/main/assets/playback.js');
const a={id:1,language:'fa',supported:true},b={id:2,language:'en',supported:true,default:true};
assert.equal(p.chooseSubtitle([a,b],[],p.prefs({subtitleLanguage:'en'})),'mkv:2');assert.equal(p.chooseSubtitle([a,b],[],p.prefs({subtitleMode:'off'})),'');assert.equal(p.chooseSubtitle([a],[{id:'en',filename:'English.srt'}],p.prefs({subtitleLanguage:'en'})),'file:en');assert.equal(p.chooseSubtitle([b],[],p.prefs({subtitleLanguage:'fa'})),'mkv:2');
assert.equal(p.delay(999),60);assert.equal(p.delay(-999),-60);assert.equal(p.time(1,1.5),-.5);assert.equal(p.time(1,-.5),1.5);assert.equal(p.language('fas'),'fa');assert.equal(p.language('en-US'),'en');
assert.equal(p.nextEpisode([{id:'same',season:1,episode:1},{id:'next-season',season:2,episode:1},{id:'next',season:1,episode:2}],{season:1,episode:1}).id,'next');assert.equal(p.nextEpisode([{season:1,episode:1}],{season:1,episode:1}),undefined);assert.equal(p.prefs({autoplayNext:false}).autoplayNext,false);
console.log('PASS: subtitle language/Off persistence selection, delay direction/bounds, next episode ordering and last-episode behavior');
