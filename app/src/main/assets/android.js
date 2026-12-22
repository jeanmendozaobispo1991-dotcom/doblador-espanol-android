// Conecta el código de la extensión con la aplicación: ajustes, traductor y voz del celular.
let cuenta = 0;
const esperas = {}, dichos = {};
window.__trad = (id, t) => { esperas[id]?.(t ? { textos: t } : null); delete esperas[id]; };
window.__voz = (que, id) => {
  const u = dichos[id];
  if (!u) return;
  if (que === 'start') return u.onstart?.();
  delete dichos[id];
  if (que === 'end') u.onend?.(); else u.onerror?.({ error: 'synthesis-failed' });
};
const chrome = {
  storage: { local: { get: async (d) => ({ ...d, ...JSON.parse(Puente.ajustes()) }) } },
  runtime: {
    sendMessage: async (m) => m.tipo !== 'TRADUCIR' ? null : new Promise((ok) => {
      const id = ++cuenta;
      esperas[id] = ok;
      Puente.traducir(id, JSON.stringify(m.textos), m.de, m.a);
    })
  }
};
class SpeechSynthesisUtterance { constructor(t) { this.text = t; this.rate = 1; this.volume = 1; } }
const speechSynthesis = {
  getVoices: () => (Puente.hayVoz() ? [{ name: 'Celular', lang: JSON.parse(Puente.ajustes()).idioma, voiceURI: '' }] : []),
  speak: (u) => { const id = ++cuenta; dichos[id] = u; Puente.hablar(id, u.text, u.rate, u.volume); },
  cancel: () => { for (const k in dichos) delete dichos[k]; Puente.callar(); }
};
