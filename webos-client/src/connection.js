(function(scope){'use strict';
function normalizeAddress(input){let text=String(input||'').trim();if(!/^https?:\/\//i.test(text))text='http://'+text;const url=new URL(text);if(!['http:','https:'].includes(url.protocol)||url.username||url.password||url.pathname!=='/'||url.search||url.hash)throw Error('Enter the phone IP address, for example 192.168.1.20:8191');if(!url.port)url.port='8191';return url.origin}
function mediaPath(path){return /^\/artwork\/(w185|w300|w780|w1280)\/[A-Za-z0-9._-]+\.(jpg|png|webp)$/.test(path)||/^\/dav\//.test(path)||/^\/images\/(movie|series)-\d+-(poster|backdrop)\.jpg$/.test(path)||/^\/api\/v1\/subtitles\/[A-Za-z0-9-]+\/image\/\d+\/\d+$/.test(path)}
const api={normalizeAddress,mediaPath};scope.SibiConnection=api;if(typeof module!=='undefined')module.exports=api;
})(typeof window!=='undefined'?window:globalThis);
