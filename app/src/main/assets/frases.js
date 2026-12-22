// Convierte los subtítulos de YouTube (json3) en frases con tiempo.
function armarFrases(json, idioma) {
  const sinEspacios = ['zh', 'ja', 'th'].includes((idioma || '').split('-')[0]);
  const eventos = (json.events || []).filter((e) => e.segs && !e.aAppend);
  const palabras = [];
  for (const e of eventos) {
    const ini = e.tStartMs / 1000;
    const fin = ini + (e.dDurationMs || 2000) / 1000;
    e.segs.forEach((s, i) => {
      const texto = (s.utf8 || '')
        .replace(/[\[(（【][^\])）】]*[\])）】]/g, ' ')   // [Música], (risas)
        .replace(/[♪♫]|>>+/g, ' ');
      const a = ini + (s.tOffsetMs || 0) / 1000;
      const sig = e.segs[i + 1];
      const b = sig && sig.tOffsetMs ? ini + sig.tOffsetMs / 1000 : fin;
      const partes = texto.split(/\s+/).filter(Boolean);
      const total = partes.reduce((n, p) => n + p.length, 0) || 1;
      let pos = 0;
      for (const p of partes) {
        // Reparte el tiempo de la línea según el largo de cada palabra.
        palabras.push({ t: p, ini: a + (b - a) * pos / total, fin: a + (b - a) * (pos + p.length) / total });
        pos += p.length;
      }
    });
  }
  palabras.sort((x, y) => x.ini - y.ini);

  const frases = [];
  let act = null;
  const cerrar = () => { if (act && /[\p{L}\p{N}]/u.test(act.origen)) frases.push(act); act = null; };
  palabras.forEach((p, i) => {
    const sig = palabras[i + 1];
    // Los subtítulos automáticos se solapan: una palabra termina cuando empieza la siguiente.
    let fin = Math.min(p.fin, p.ini + 0.15 + p.t.length * (sinEspacios ? 0.35 : 0.12));
    if (sig) fin = Math.min(fin, Math.max(sig.ini, p.ini + 0.05));
    if (!act) act = { ini: p.ini, fin, origen: p.t };
    else { act.origen += (sinEspacios ? '' : ' ') + p.t; act.fin = fin; }
    const n = act.origen.length * (sinEspacios ? 2.5 : 1);
    const pausa = sig ? sig.ini - fin : 9;
    const abrev = /(^|\s)(Mr|Mrs|Ms|Dr|St|vs|Sr|Sra|[A-Z])\.$/.test(act.origen);
    if ((/[.!?。！？…]["'”’)]*$/.test(p.t) && !abrev && n > 12) || pausa > 0.8 ||
        (n > 90 && /[,;:、，]$/.test(p.t)) || (n > 110 && pausa > 0.25) || n > 170) cerrar();
  });
  cerrar();
  return frases;
}
