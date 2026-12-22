// Ajustes y elección de voz. Lo usan YouTube y el menú.
const AJUSTES = {
  modo: 'gratis',    // 'gratis' (subtítulos) o 'premium' (Gemini escucha el audio)
  idioma: 'es',
  voz: '',           // vacío = automática
  original: 15,      // volumen del audio original, %
  doblaje: 100,      // volumen de la voz, %
  velocidad: 1.5,    // velocidad máxima de la voz (modo gratis)
  esperar: true,     // pausar el video un instante si la voz se atrasa (modo gratis)
  subtitulos: true,  // mostrar la traducción en pantalla
  auto: false        // doblar cada video de YouTube sin pulsar nada (modo gratis)
};
const IDIOMAS = {
  es: 'Español', en: 'Inglés', pt: 'Portugués', fr: 'Francés', it: 'Italiano', de: 'Alemán',
  ja: 'Japonés', ko: 'Coreano', ru: 'Ruso', ar: 'Árabe', hi: 'Hindi', tr: 'Turco', pl: 'Polaco', nl: 'Neerlandés'
};
const base = (c) => (c || '').toLowerCase().replace('_', '-').split('-')[0];

function vocesPara(idioma) {
  const puntos = (v) => {
    let p = 0;
    if (/natural/i.test(v.name)) p += 10;
    else if (/google/i.test(v.name)) p += 5;
    if (base(idioma) === 'es' && !/^es[-_]ES/i.test(v.lang)) p += 6; // preferir voces latinas
    if (/^es[-_]PE/i.test(v.lang)) p += 1;
    return p;
  };
  return speechSynthesis.getVoices()
    .filter((v) => base(v.lang) === base(idioma))
    .sort((a, b) => puntos(b) - puntos(a));
}
