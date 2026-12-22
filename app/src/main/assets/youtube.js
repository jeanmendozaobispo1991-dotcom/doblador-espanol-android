// Modo gratis: subtítulos -> traducción -> voz del navegador, sincronizada con el video.
(() => {
  const ERRORES = {
    'sin-video': 'No pude leer este video. Recarga la página.',
    'bloqueado': 'YouTube no deja ver este video sin iniciar sesión. Usa el modo con clave.',
    'sin-subtitulos': 'Este video no tiene subtítulos. Usa el modo con clave de Gemini.',
    'sin-acceso': 'YouTube no entregó los subtítulos. Recarga e intenta otra vez.',
    'ya-esta': 'Este video ya está en ese idioma.',
    'sin-voz': 'Tu celular no tiene voz en ese idioma. Descárgala desde los ajustes de la aplicación.',
    'sin-permiso': 'Pulsa Doblar otra vez.',
    'traductor': 'El traductor gratuito no responde. Intenta más tarde.'
  };
  let cfg = { ...AJUSTES };
  let S = null;            // sesión de doblaje en curso
  let n = 0;
  let cps = 15;            // letras por segundo que dice la voz a velocidad normal
  let estado = { e: 'inactivo', texto: 'Doblar' };

  const rep = () => document.getElementById('movie_player');
  const video = () => rep()?.querySelector('video');
  const idVideo = () => location.pathname === '/watch' && new URL(location.href).searchParams.get('v');
  const dormir = (ms) => new Promise((r) => setTimeout(r, ms));

  // ---------- Botón y subtítulo (los dibuja la aplicación) ----------
  const LIBRE = 'Doblar este video';
  function poner(e, texto) { estado = { e, texto }; Puente.estado(e, texto); }
  function subtitulo(t) { Puente.subtitulo(cfg.subtitulos && t ? t : ''); }

  // ---------- Inicio y fin ----------
  const alternar = () => (S ? (parar(), poner('inactivo', LIBRE)) : iniciar());

  function pedirSubtitulos() {
    const mio = ++n;
    return new Promise((ok) => {
      const fin = (r) => { clearTimeout(t); window.removeEventListener('message', oir); ok(r); };
      const oir = (e) => { if (e.source === window && e.data?.doblador === 'respuesta' && e.data.n === mio) fin(e.data); };
      const t = setTimeout(() => fin({ error: 'sin-acceso' }), 20000);
      window.addEventListener('message', oir);
      window.postMessage({ doblador: 'pedir', n: mio, idioma: cfg.idioma }, location.origin);
    });
  }

  async function iniciar() {
    if (S || !idVideo() || !video()) return;
    cfg = await chrome.storage.local.get(AJUSTES);
    if (S) return;
    const s = S = { id: idVideo(), v: video(), F: [], i: 0, habla: null, retenido: false, gen: 0, fallos: 0, traduciendo: false };
    poner('cargando', 'Preparando…');
    chrome.runtime.sendMessage({ tipo: 'GRATIS_INICIA' }).catch(() => {});
    for (let i = 0; i < 50 && !vocesPara(cfg.idioma).length; i++) await dormir(100);
    if (S !== s) return;
    if (!vocesPara(cfg.idioma).length) return fallar('sin-voz');
    const r = await pedirSubtitulos();
    if (S !== s) return;
    if (r.error) return fallar(r.error);
    s.F = armarFrases(r.json, r.idioma);
    if (!s.F.length) return fallar('sin-subtitulos');
    s.origen = r.idioma;
    if (r.directa) s.F.forEach((f) => { f.txt = f.origen; });
    s.vol = s.v.volume;
    s.alBuscar = () => { callar(); reubicar(); };
    s.alPlay = () => { s.retenido = false; };
    s.alVolumen = () => { if (s.puesto != null && Math.abs(s.v.volume - s.puesto) > 0.01) { s.vol = s.v.volume; s.puesto = null; } };
    s.v.addEventListener('seeking', s.alBuscar);
    s.v.addEventListener('play', s.alPlay);
    s.v.addEventListener('volumechange', s.alVolumen);
    reubicar();
    s.reloj = setInterval(paso, 100);
    poner('activo', 'Detener doblaje');
  }

  function parar() {
    const s = S;
    if (!s) return;
    callar();
    S = null;
    clearInterval(s.reloj);
    if (s.alBuscar) {
      s.v.removeEventListener('seeking', s.alBuscar);
      s.v.removeEventListener('play', s.alPlay);
      s.v.removeEventListener('volumechange', s.alVolumen);
      s.v.volume = s.vol;
    }
    if (s.retenido) s.v.play().catch(() => {});
    subtitulo('');
  }
  function fallar(cual) { parar(); poner('error', ERRORES[cual] || ERRORES.traductor); }

  // ---------- Traducción por adelantado ----------
  async function traducir() {
    const s = S;
    if (s.traduciendo) return;
    const lote = [];
    for (let i = s.i; i < Math.min(s.i + 24, s.F.length) && lote.length < 12; i++) if (s.F[i].txt === undefined) lote.push(s.F[i]);
    // Espera a juntar varias, salvo que haga falta ya.
    if (!lote.length || (lote.length < 8 && s.F[s.i]?.txt !== undefined && s.F[s.i + 4]?.txt !== undefined && s.i + 24 < s.F.length)) return;
    s.traduciendo = true;
    const textos = lote.map((f) => f.origen);
    const r = await chrome.runtime.sendMessage({ tipo: 'TRADUCIR', textos, de: s.origen, a: cfg.idioma }).catch(() => null);
    let t = r?.textos || await traductorDelNavegador(textos, s.origen);
    if (S !== s) return;
    s.traduciendo = false;
    if (t) { s.errT = 0; lote.forEach((f, i) => { f.txt = t[i]; }); return; }
    s.errT = (s.errT || 0) + 1;
    if (s.errT >= 3) fallar('traductor');
    else { s.traduciendo = true; await dormir(1500 * s.errT); s.traduciendo = false; }
  }
  // Respaldo: el traductor que Chrome trae incorporado (funciona dentro de la PC).
  // La primera vez Chrome lo descarga; se espera un poco y, si no alcanza, sirve para el próximo intento.
  let tr = null, trPar = '';
  const conTope = (p, ms) => Promise.race([p, dormir(ms).then(() => { throw new Error('tardó demasiado'); })]);
  async function traductorDelNavegador(textos, de) {
    try {
      const par = { sourceLanguage: base(de), targetLanguage: base(cfg.idioma) };
      const clave = par.sourceLanguage + par.targetLanguage;
      if (!('Translator' in self)) return null;
      if (trPar !== clave) {
        trPar = clave;
        tr = Translator.create(par);
        tr.catch(() => { trPar = ''; });
      }
      const t = await conTope(tr, 6000);
      return await conTope((async () => {
        const r = [];
        for (const x of textos) r.push(await t.translate(x));
        return r;
      })(), 15000);
    } catch { return null; }
  }

  // ---------- Sincronía ----------
  function reubicar() {
    const t = S.v.currentTime;
    const i = S.F.findIndex((f) => f.ini >= t - 1.5);
    S.i = i < 0 ? S.F.length : i;
    subtitulo('');
  }
  function callar() {
    if (!S) return;
    S.gen++;
    if (S.habla) { S.habla = null; speechSynthesis.cancel(); }
  }
  function retener() { if (!S.retenido && !S.v.paused) { S.retenido = true; S.v.pause(); } }
  function soltar() { if (S.retenido) { S.retenido = false; S.v.play().catch(() => {}); } }

  function paso() {
    const s = S, v = s.v;
    if (idVideo() !== s.id) { parar(); poner('inactivo', LIBRE); return; }
    if (rep().classList.contains('ad-showing')) {       // publicidad: no doblar
      if (s.habla) { const i = s.habla.i; callar(); s.i = i; subtitulo(''); }
      if (s.puesto != null) { v.volume = s.vol; s.puesto = null; }
      s.anuncio = true;
      return;
    }
    if (s.anuncio) { s.anuncio = false; reubicar(); }
    const quiero = s.vol * cfg.original / 100;
    if (s.puesto == null || Math.abs(s.puesto - quiero) > 0.001) { s.puesto = quiero; v.volume = quiero; }

    if (v.paused && !s.retenido) {                      // lo pausó la persona
      if (s.habla) { const i = s.habla.i; callar(); s.i = i; }
      return;
    }
    traducir();
    const t = v.currentTime;
    if (s.habla) {
      if (performance.now() > s.habla.limite) callar(); // la voz se quedó colgada
      else { if (cfg.esperar && s.F[s.i] && t > s.F[s.i].ini + 0.5) retener(); return; }
    }
    if (!cfg.esperar) while (s.F[s.i + 1] && t > s.F[s.i + 1].ini + 0.5) s.i++;
    const f = s.F[s.i];
    if (!f || t < f.ini - 0.05) {
      soltar();
      if (s.ultima && t > s.ultima.fin + 1.2) { s.ultima = null; subtitulo(''); }
      return;
    }
    if (f.txt === undefined) { if (cfg.esperar) retener(); return; }
    decir(f);
  }

  function decir(f) {
    const s = S, v = s.v, sig = s.F[s.i + 1];
    const gen = ++s.gen, i = s.i++;
    s.ultima = f;
    if (!/[\p{L}\p{N}]/u.test(f.txt)) return;
    const hueco = Math.max(0.3, ((sig ? sig.ini : f.fin + 1.5) - v.currentTime) / v.playbackRate);
    const vel = Math.min(Math.max(f.txt.length / cps / hueco, 1), Math.max(1, cfg.velocidad));
    const u = new SpeechSynthesisUtterance(f.txt);
    const voces = vocesPara(cfg.idioma);
    u.voice = voces.find((x) => x.voiceURI === cfg.voz) || voces[0];
    u.lang = u.voice?.lang || cfg.idioma;
    u.rate = vel;
    u.volume = cfg.doblaje / 100;
    let t0 = performance.now();
    s.habla = { i, u, limite: t0 + (f.txt.length / cps) * 3000 + 6000 };
    u.onstart = () => { t0 = performance.now(); };
    u.onend = () => {
      if (S !== s || s.gen !== gen) return;
      const dt = (performance.now() - t0) / 1000;
      if (f.txt.length > 25 && dt > 0.5) cps = Math.min(25, Math.max(8, cps * 0.7 + 0.3 * f.txt.length / dt / vel));
      s.fallos = 0;
      s.habla = null;
      paso();
    };
    u.onerror = (e) => {
      if (S !== s || s.gen !== gen) return;
      s.habla = null;
      if (e.error === 'not-allowed') fallar('sin-permiso');
      else if (++s.fallos >= 3) fallar('sin-voz');
    };
    subtitulo(f.txt);
    if (s.retenido) soltar();
    speechSynthesis.speak(u);
  }

  // ---------- Eventos ----------
  // En la versión móvil se cambia de video sin recargar, así que se vigila la dirección.
  let visto = null, listo = false;
  setInterval(() => {
    const id = idVideo() && video() ? idVideo() : null;
    if (id !== visto) {
      visto = id;
      if (S && S.id !== id) parar();
      if (!S) poner(id ? 'inactivo' : 'sin-video', id ? LIBRE : 'Elige un video para doblar');
    }
    if (id && !listo) { listo = true; Puente.listo(); }
  }, 500);
  window.__dbl = { alternar, iniciar, pausar: () => { if (S) { S.retenido = false; S.v.pause(); paso(); } } };
})();
