package pe.doblador.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Ajustes guardados solo en este celular. */
final class Ajustes {
    static final String[] CODIGOS = {"es", "en", "pt", "fr", "it", "de", "ja", "ko", "ru", "ar", "hi", "tr", "pl", "nl"};
    static final String[] NOMBRES = {"Español", "Inglés", "Portugués", "Francés", "Italiano", "Alemán", "Japonés", "Coreano", "Ruso", "Árabe", "Hindi", "Turco", "Polaco", "Neerlandés"};
    // Voces fijas de Gemini. La primera opción copia la voz de quien habla.
    static final String[] VOCES_GEMINI = {"", "Kore", "Aoede", "Leda", "Zephyr", "Sulafat", "Despina", "Puck", "Charon", "Fenrir", "Orus", "Algieba", "Iapetus"};
    static final String[] NOMBRES_GEMINI = {"Imitar la voz original", "Mujer 1 (Kore)", "Mujer 2 (Aoede)", "Mujer 3 (Leda)", "Mujer 4 (Zephyr)", "Mujer 5 (Sulafat)", "Mujer 6 (Despina)",
        "Hombre 1 (Puck)", "Hombre 2 (Charon)", "Hombre 3 (Fenrir)", "Hombre 4 (Orus)", "Hombre 5 (Algieba)", "Hombre 6 (Iapetus)"};
    final SharedPreferences p;

    Ajustes(Context c) { p = c.getSharedPreferences("ajustes", Context.MODE_PRIVATE); }

    String clave() { return p.getString("clave", ""); }
    String idioma() { return p.getString("idioma", "es"); }
    String vozGemini() { return p.getString("vozGemini", ""); }
    String voz() { return p.getString("voz", ""); }          // vacío = automática
    String app() { return p.getString("app", ""); }
    int tono() { return p.getInt("tono", 100); }
    int original() { return p.getInt("original", 15); }
    int doblaje() { return p.getInt("doblaje", 100); }
    boolean bajar() { return p.getBoolean("bajar", true); }
    boolean cortar() { return p.getBoolean("cortar", true); }
    boolean subtitulos() { return p.getBoolean("subtitulos", true); }

    private static String mes() { return new SimpleDateFormat("yyyy-MM", Locale.US).format(new Date()); }
    long segundos() { return mes().equals(p.getString("usoMes", "")) ? p.getLong("usoSeg", 0) : 0; }
    void sumar(long seg) { p.edit().putLong("usoSeg", segundos() + seg).putString("usoMes", mes()).apply(); }
}
