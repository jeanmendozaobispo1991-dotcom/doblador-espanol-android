// Página que imita a YouTube móvil: reproductor, subtítulos en inglés y permiso «pot».
const http = require('http'), fs = require('fs');
const lineas = ['Hello everyone and welcome back to the channel.', 'Today we are going to cook a very simple rice.', 'First you need to wash the rice three times.',
  'Then add two cups of water and a little salt.', 'Now we wait for twenty minutes.', 'Thanks for watching and see you next time.'];
let t = 2000; const events = [];
for (const l of lineas) { const p = l.split(' '); events.push({ tStartMs: t, dDurationMs: 5000, segs: p.map((x, i) => ({ utf8: (i ? ' ' : '') + x, tOffsetMs: i * 330 })) }); t += p.length * 330 + 500; }
const html = `<!doctype html><meta name=viewport content="width=device-width"><body><div id=movie_player><video src="/v.webm" style="width:100%" autoplay playsinline></video></div><script>
const p=document.getElementById('movie_player'),id=()=>new URL(location).searchParams.get('v');
p.getPlayerResponse=()=>({videoDetails:{videoId:id()},captions:{playerCaptionsTracklistRenderer:{captionTracks:[{baseUrl:'/api/timedtext?v='+id()+'&lang=en&kind=asr',languageCode:'en',kind:'asr'}]}}});
p.loadModule=()=>fetch('/api/timedtext?v='+id()+'&lang=en&kind=asr&pot=OK');p.setOption=()=>{};</script>`;
http.createServer((q, r) => {
  if (q.url.startsWith('/v.webm')) { r.writeHead(200, { 'content-type': 'video/webm' }); return r.end(fs.readFileSync(__dirname + '/v.webm')); }
  if (q.url.startsWith('/api/timedtext')) return r.end(q.url.includes('pot=OK') ? JSON.stringify({ events }) : '');
  r.writeHead(200, { 'content-type': 'text/html' }); r.end(html);
}).listen(8766);
