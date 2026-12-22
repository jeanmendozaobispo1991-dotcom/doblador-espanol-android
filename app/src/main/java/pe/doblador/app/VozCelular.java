package pe.doblador.app;

import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Voces instaladas en el celular para el modo gratis. */
final class VozCelular {
    /** Las del idioma pedido. En español van primero las latinas; en cada país, las de mejor calidad. */
    static List<Voice> lista(TextToSpeech tts, String idioma) {
        List<Voice> r = new ArrayList<>();
        Set<Voice> todas = null;
        try { todas = tts.getVoices(); } catch (RuntimeException e) { /* algunos motores no las listan */ }
        if (todas == null) return r;
        String clave = new Locale(idioma).getISO3Language();
        for (Voice v : todas) {
            Set<String> f = v.getFeatures();
            if (f != null && f.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) continue;
            if (v.getName().endsWith("-language")) continue;    // repite la voz principal del idioma
            try { if (v.getLocale().getISO3Language().equals(clave)) r.add(v); } catch (RuntimeException e) { /* idioma sin código */ }
        }
        r.sort(Comparator.comparingInt(VozCelular::region).thenComparing(Comparator.comparingInt(Voice::getQuality).reversed()).thenComparing(Voice::getName));
        return r;
    }
    private static int region(Voice v) {
        String p = v.getLocale().getCountry();
        return p.equals("PE") ? 0 : p.equals("ES") || p.equals("ESP") ? 2 : 1;
    }

    /** Aplica la voz guardada o, si no hay, la mejor. Devuelve false si el celular no tiene voz en ese idioma. */
    static boolean aplicar(TextToSpeech tts, String idioma, String guardada) {
        List<Voice> l = lista(tts, idioma);
        for (Voice v : l) if (v.getName().equals(guardada)) return tts.setVoice(v) == TextToSpeech.SUCCESS;
        for (Voice v : l) if (!v.isNetworkConnectionRequired() && tts.setVoice(v) == TextToSpeech.SUCCESS) return true;
        return tts.setLanguage(new Locale(idioma)) >= TextToSpeech.LANG_AVAILABLE;
    }
    private VozCelular() { }
}
