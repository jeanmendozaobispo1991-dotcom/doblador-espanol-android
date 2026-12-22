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
            try { if (v.getLocale().getISO3Language().equals(clave)) r.add(v); } catch (RuntimeException e) { /* idioma sin código */ }
        }
        if (BuildConfig.DEBUG) for (Voice v : r) android.util.Log.i("Doblador", "disponible: " + v);
        // «es-US-language» repite la voz principal: solo se deja si no hay otras.
        List<Voice> propias = new ArrayList<>();
        for (Voice v : r) {
            if (v.getName().endsWith("-language")) continue;
            // Cada voz suele venir dos veces: guardada en el celular (-local) y por internet (-network).
            int igual = -1;
            for (int i = 0; i < propias.size(); i++) if (raiz(propias.get(i)).equals(raiz(v))) igual = i;
            if (igual < 0) propias.add(v);
            else if (comodidad(v) < comodidad(propias.get(igual))) propias.set(igual, v);
        }
        if (!propias.isEmpty()) r = propias;
        r.sort(Comparator.comparingInt((Voice v) -> porDescargar(v) ? 1 : 0).thenComparingInt(VozCelular::region).thenComparing(Comparator.comparingInt(Voice::getQuality).reversed()).thenComparing(Voice::getName));
        return r;
    }
    /** Nombre que no cambia aunque la voz pase de internet a estar descargada. */
    static String raiz(Voice v) { return v.getName().replaceAll("-(local|network)$", ""); }
    /** 0: ya está en el celular; 1: usa internet; 2: hay que descargarla. */
    private static int comodidad(Voice v) { return porDescargar(v) ? 2 : v.isNetworkConnectionRequired() ? 1 : 0; }
    static boolean porDescargar(Voice v) {
        if (v.isNetworkConnectionRequired()) return false;
        Set<String> f = v.getFeatures();
        return f != null && f.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED);
    }
    private static int region(Voice v) {
        String p = v.getLocale().getCountry();
        return p.equals("PE") ? 0 : p.equals("ES") || p.equals("ESP") ? 2 : 1;
    }

    /** Aplica la voz guardada o, si no hay, la mejor. Devuelve false si el celular no tiene voz en ese idioma. */
    static boolean aplicar(TextToSpeech tts, String idioma, String guardada) {
        List<Voice> l = lista(tts, idioma);
        for (Voice v : l) if (raiz(v).equals(guardada) && tts.setVoice(v) == TextToSpeech.SUCCESS) return true;
        for (Voice v : l) if (!v.isNetworkConnectionRequired() && !porDescargar(v) && tts.setVoice(v) == TextToSpeech.SUCCESS) return true;
        return tts.setLanguage(new Locale(idioma)) >= TextToSpeech.LANG_AVAILABLE;
    }
    private VozCelular() { }
}
