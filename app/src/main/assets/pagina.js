// Corre dentro de la página de YouTube: consigue los subtítulos a través del propio reproductor.
(() => {
  const vistas = new Map(); // videoId -> última dirección de subtítulos que pidió YouTube
  new PerformanceObserver((l) => {
    for (const e of l.getEntries()) {
      if (!e.name.includes('/api/timedtext')) continue;
      const u = new URL(e.name);
      vistas.set(u.searchParams.get('v'), u);
    }
  }).observe({ type: 'resource', buffered: true });

  const dormir = (ms) => new Promise((r) => setTimeout(r, ms));
  const reproductor = () => document.getElementById('movie_player');

  async function bajar(url) {
    url.searchParams.set('fmt', 'json3');
    url.searchParams.delete('tlang');
    try {
      const r = await fetch(url.href);
      const j = r.ok ? JSON.parse(await r.text()) : null;
      return j && j.events && j.events.length ? j : null;
    } catch { return null; }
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

  async function obtener(idioma) {
    const rep = reproductor();
    let datos = null;
    for (let i = 0; i < 20; i++) {
      datos = rep && rep.getPlayerResponse && rep.getPlayerResponse();
      if (datos && datos.videoDetails && datos.videoDetails.videoId === new URL(location.href).searchParams.get('v')) break;
      datos = null;
      await dormir(250);
    }
    if (!datos) return { error: 'sin-video' };
    const id = datos.videoDetails.videoId;
    const pistas = datos.captions?.playerCaptionsTracklistRenderer?.captionTracks || [];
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
    for (let i = 0; i < 30 && !vistas.has(id); i++) await dormir(200);
    if (vistas.has(id)) json = await bajar(combinar(pista, vistas.get(id)));
    if (boton && encendido() !== antes) boton.click();
    return json ? listo(json) : { error: 'sin-acceso' };
  }

  window.addEventListener('message', async (e) => {
    if (e.source !== window || e.data?.doblador !== 'pedir') return;
    let r;
    try { r = await obtener(e.data.idioma); } catch { r = { error: 'sin-acceso' }; }
    window.postMessage({ doblador: 'respuesta', n: e.data.n, ...r }, location.origin);
  });
})();
