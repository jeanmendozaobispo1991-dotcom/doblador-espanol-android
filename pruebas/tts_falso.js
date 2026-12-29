// Imita la voz de Gemini: revisa la clave y la voz, falla una vez a propósito y responde con un tono en WAV.
const http = require('http'), fs = require('fs'); let n = 0;
http.createServer((q, r) => { let b = ''; q.on('data', (x) => b += x); q.on('end', () => {
  const d = JSON.parse(b), t = d.contents[0].parts[0].text; n++;
  fs.appendFileSync('tts.log', JSON.stringify({ n, url: q.url, clave: q.headers['x-goog-api-key'], voz: d.generationConfig.speechConfig.voiceConfig.voice, t }) + '\n');
  if (n === 1) { r.writeHead(503); return r.end('{}'); }
  const m = 24000 * 2, w = Buffer.alloc(44 + m * 2); w.write('RIFF', 0); w.writeUInt32LE(36 + m * 2, 4); w.write('WAVEfmt ', 8); w.writeUInt32LE(16, 16); w.writeUInt16LE(1, 20); w.writeUInt16LE(1, 22);
  w.writeUInt32LE(24000, 24); w.writeUInt32LE(48000, 28); w.writeUInt16LE(2, 32); w.writeUInt16LE(16, 34); w.write('data', 36); w.writeUInt32LE(m * 2, 40);
  for (let i = 0; i < m; i++) w.writeInt16LE(8000 * Math.sin(i * 440 * 2 * Math.PI / 24000), 44 + i * 2);
  r.writeHead(200, { 'content-type': 'application/json' }); r.end(JSON.stringify({ candidates: [{ content: { parts: [{ inlineData: { mimeType: 'audio/wav', data: w.toString('base64') } }] } }] }));
}); }).listen(8767);
