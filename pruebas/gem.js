// Gemini falso para las pruebas: responde voz y texto, y corta la conexión a propósito.
const {WebSocketServer}=require('ws');const fs=require('fs');
const w=new WebSocketServer({port:8765});let n=0;const L=(...a)=>fs.appendFileSync('gem.log',a.join(' ')+'\n');
w.on('connection',(s,q)=>{const id=++n;let c=0;L('conn',id,q.url.split('?')[1]);
 s.on('message',m=>{const d=JSON.parse(m);
  if(d.setup){L('setup',id,JSON.stringify(d.setup));
   if(q.url.includes('mala'))return s.close(1007,'API key not valid. Please pass a valid API key.');
   if(id===1)return s.close(1008,'models/gemini-4-live-translate is not found');
   return s.send(Buffer.from(JSON.stringify({setupComplete:{}})))}
  c++;const b=Buffer.from(d.realtimeInput.audio.data,'base64');if(c===1||c%50==0)L('audio',id,c,b.length,Math.max(...new Int16Array(b.buffer,b.byteOffset,b.length/2)));
  // Una respuesta de 100 ms por cada 100 ms recibidos, como en la realidad.
  s.send(Buffer.from(JSON.stringify({serverContent:{modelTurn:{parts:[{inlineData:{data:Buffer.alloc(4800,1).toString('base64'),mimeType:'audio/pcm;rate=24000'}}]},...(c%10==0?{outputTranscription:{text:' hola mundo '+c}}:{})}})));
  if(id===3&&c===5)for(let i=0;i<6;i++)s.send(Buffer.from(JSON.stringify({serverContent:{modelTurn:{parts:[{inlineData:{data:Buffer.alloc(48000,1).toString('base64'),mimeType:'audio/pcm;rate=24000'}}]}}})));
  if(id===2&&c===30){L('corte',id);s.terminate()}
  if(id===3&&c===30){L('goaway',id);s.send(JSON.stringify({goAway:{timeLeft:'5s'}}));setTimeout(()=>s.close(),5000)}
 });s.on('close',()=>L('close',id,c))});
