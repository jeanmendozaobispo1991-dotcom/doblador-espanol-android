// Corre dentro de la página de YouTube: consigue los subtítulos a través del propio reproductor.
(() => {
  const vistas = new Map(); // videoId -> última dirección de subtítulos que pidió YouTube
  const propias = new Set(); // las que pedimos nosotros no cuentan: no llevan el permiso
  new PerformanceObserver((l) => {
    for (const e of l.getEntries()) {
      if (!e.name.includes('/api/timedtext') || propias.has(e.name)) continue;
      const u = new URL(e.name);
      vistas.set(u.searchParams.get('v'), u);
    }
  }).observe({ type: 'resource', buffered: true });

  const dormir = (ms) => new Promise((r) => setTimeout(r, ms));
  const reproductor = () => document.getElementById('movie_player');

  async function bajar(url) {
    url.searchParams.set('fmt', 'json3');
    url.searchParams.delete('tlang');
    propias.add(url.href);
    // Si se corta la red, se intenta otra vez. Una respuesta vacía no se repite: falta el permiso.
    for (let i = 0; i < 4; i++) {
      try {
        const r = await fetch(url.href);
        const t = r.ok ? await r.text() : '';
        const j = t ? JSON.parse(t) : null;
        return j && j.events && j.events.length ? j : null;
      } catch (e) { console.log('dbl reintento: ' + e); await dormir(500 * (i + 1)); }
    }
    return null;
  }

  function combinar(pista, vista) {
    const u = new URL(pista.baseUrl, location.origin);
    for (const [k, v] of vista.searchParams) {
      if (!u.searchParams.has(k) && !['lang', 'kind', 'name', 'tlang'].includes(k)) u.searchParams.set(k, v);
    }
    return u;
  }

  function elegir(pistas, idioma) {
    const b = (c) => (c || '').toLowerCase().split('-')[0];
    const auto = pistas.find((p) => p.kind === 'asr');
    const hablado = auto && b(auto.languageCode);
    if (hablado === b(idioma)) return { yaEsta: true };
    const manual = pistas.filter((p) => p.kind !== 'asr');
    const directa = manual.find((p) => b(p.languageCode) === b(idioma));
    if (directa) return { pista: directa, directa: true };
    return { pista: manual.find((p) => b(p.languageCode) === hablado) || auto ||
                    manual.find((p) => b(p.languageCode) === 'en') || manual[0] };
  }

  // Saca un objeto JSON de un texto, empezando en la primera llave después de i.
  function recortar(t, i) {
    const a = t.indexOf('{', i);
    let n = 0, enTexto = false;
    for (let k = a; k >= 0 && k < t.length; k++) {
      const c = t[k];
      if (enTexto) { if (c === '\\') k++; else if (c === '"') enTexto = false; }
      else if (c === '"') enTexto = true;
      else if (c === '{') n++;
      else if (c === '}' && --n === 0) return JSON.parse(t.slice(a, k + 1));
    }
    return null;
  }
  async function desdeHtml(id) {
    const t = await (await fetch('/watch?v=' + id)).text();
    for (const m of t.matchAll(/ytInitialPlayerResponse\s*=\s*(?=['{])/g)) {
      try { const d = leerDatos(t, m.index + m[0].length); if (d?.videoDetails) return d; } catch {}
    }
    return null;
  }
  function leerDatos(t, j) {
    if (t[j] !== "'") return recortar(t, j);
    // La versión móvil lo guarda como texto con códigos \xNN.
    const crudo = t.slice(j + 1, t.indexOf("';", j))
      .replace(/\\(x([0-9a-f]{2})|u([0-9a-f]{4})|.)/gi, (_, c, x, u) => (x || u ? String.fromCharCode(parseInt(x || u, 16)) : c));
    return JSON.parse(crudo);
  }
  // El reproductor de escritorio entrega los datos; el móvil no siempre, así que hay otros dos caminos.
  async function datosDe(id) {
    const sirve = (d) => d && d.videoDetails && d.videoDetails.videoId === id;
    for (let i = 0; i < 12; i++) {
      const d = reproductor()?.getPlayerResponse?.();
      if (sirve(d)) return d;
      let g = window.ytInitialPlayerResponse;
      if (typeof g === 'string') try { g = JSON.parse(g); } catch { g = null; }
      if (sirve(g)) return g;
      await dormir(250);
    }
    try { const d = await desdeHtml(id); if (sirve(d)) return d; } catch (e) { console.log('dbl html ' + e); }
    return null;
  }

  async function obtener(idioma) {
    const rep = reproductor();
    const datos = await datosDe(new URL(location.href).searchParams.get('v'));
    const permiso = window.ytInitialPlayerResponse?.playabilityStatus?.status;
    if (!datos && permiso && permiso !== 'OK') return { error: 'bloqueado' };
    if (!datos) {
      console.log('dbl sin datos: ' + JSON.stringify({ rep: !!rep, api: typeof rep?.getPlayerResponse, global: typeof window.ytInitialPlayerResponse }));
      return { error: 'sin-video' };
    }
    const id = datos.videoDetails.videoId;
    const pistas = datos.captions?.playerCaptionsTracklistRenderer?.captionTracks || [];
    if (!pistas.length) console.log('dbl sin pistas: ' + datos.playabilityStatus?.status + ' ' + (datos.playabilityStatus?.reason || ''));
    if (!pistas.length) return { error: 'sin-subtitulos' };
    const { pista, directa, yaEsta } = elegir(pistas, idioma);
    if (yaEsta) return { error: 'ya-esta' };
    const listo = (json) => ({ videoId: id, json, idioma: pista.languageCode, directa: !!directa });

    let json = vistas.has(id) && await bajar(combinar(pista, vistas.get(id)));
    json = json || await bajar(new URL(pista.baseUrl, location.origin));
    if (json) return listo(json);

    // YouTube a veces exige un permiso que solo genera el reproductor: activamos sus subtítulos un momento.
    const boton = document.querySelector('.ytp-subtitles-button');
    const encendido = () => boton && boton.getAttribute('aria-pressed') === 'true';
    const antes = encendido();
    vistas.delete(id);
    try {
      if (antes) boton.click();
      if (boton) boton.click(); else rep.loadModule('captions');
      rep.setOption?.('captions', 'track', { languageCode: pista.languageCode, kind: pista.kind });
    } catch {}
    let probada = null;
    for (let i = 0; i < 35 && !json; i++) {
      const v = vistas.get(id);
      if (v && v !== probada) { probada = v; json = await bajar(combinar(pista, v)); }
      if (!json) await dormir(200);
    }
    if (boton && encendido() !== antes) boton.click();
    if (!json) console.log('dbl sin acceso: ' + JSON.stringify({ boton: !!boton, vista: String(vistas.get(id) || ''), cargar: typeof rep?.loadModule, base: pista.baseUrl.slice(0, 400), estado: datos.playabilityStatus?.status }));
    return json ? listo(json) : { error: 'sin-acceso' };
  }

  window.addEventListener('message', async (e) => {
    if (e.source !== window || e.data?.doblador !== 'pedir') return;
    let r;
    try { r = await obtener(e.data.idioma); } catch { r = { error: 'sin-acceso' }; }
    window.postMessage({ doblador: 'respuesta', n: e.data.n, ...r }, location.origin);
  });
})();
