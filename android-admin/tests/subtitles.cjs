const assert=require('assert');const s=require('../app/src/main/assets/subtitles.js');
const srt='1\r\n00:00:01,200 --> 00:00:03,400\r\nسلام <i>دنیا</i>\r\n\r\n2\r\n00:00:04.000 --> 00:00:06.000\r\nSecond line\r\n';const events=s.parse(srt,'fa.srt');assert.equal(events.length,2);assert.equal(events[0].cues[0].text,'سلام دنیا');assert.equal(events[0].start,1.2);assert.equal(events[0].end,3.4);
assert.equal(s.parse('WEBVTT\n\n00:01.000 --> 00:04.000 align:center\nVTT &amp; safe\n','en.vtt')[0].cues[0].text,'VTT & safe');
assert.equal(s.parse('[Script Info]\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\nDialogue: 0,0:00:01.20,0:00:03.45,Default,,0,0,0,,{\\i1}Hello, world\\NNext line','en.ass')[0].cues[0].text,'Hello, world\nNext line');
const utf16=Buffer.concat([Buffer.from([255,254]),Buffer.from(srt,'utf16le')]);assert(s.decode(utf16).includes('سلام'));
const legacy=new Uint8Array([0xd3,0xe1,0xc7,0xe3]);assert.equal(s.decode(legacy),'سلام');
assert.throws(()=>s.parse('no subtitles','bad.srt'));assert.equal(s.clean('<img src=x onerror=alert(1)>Safe'),'Safe');console.log('PASS: SRT/VTT/ASS, Persian UTF-8/UTF-16/Windows-1256, cue timing, newline and safe plain text');

assert.deepEqual(s.normalizeStyle({size:999,opacity:-1,color:'url(evil)',edge:'bad'}),{...s.defaults,size:48,opacity:0});assert.equal(s.normalizeStyle({color:'#ffd54f',edge:'shadow',shadow:6}).shadow,6);console.log('PASS: subtitle appearance defaults, bounds and CSS value validation');

assert.equal(s.preferredTrack([{id:1,supported:true,language:'en',default:true},{id:2,supported:true,language:'fa'}]),'mkv:2');
assert.equal(s.preferredTrack([{id:1,supported:true,language:'en',default:true}],[{id:'fa',filename:'Film.fa.srt'}]),'file:fa');
assert.equal(s.preferredTrack([{id:1,supported:false,language:'fa'},{id:2,supported:true,default:true}]),'mkv:2');
assert.equal(s.preferredTrack([],[]),'');
console.log('PASS: automatic Persian/default/first subtitle priority and unsupported/empty tracks');
