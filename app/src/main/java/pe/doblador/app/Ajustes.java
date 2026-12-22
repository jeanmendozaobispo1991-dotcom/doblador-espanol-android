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
    final SharedPreferences p;

    Ajustes(Context c) { p = c.getSharedPreferences("ajustes", Context.MODE_PRIVATE); }

    String clave() { return p.getString("clave", ""); }
    String idioma() { return p.getString("idioma", "es"); }
    int original() { return p.getInt("original", 15); }
    int doblaje() { return p.getInt("doblaje", 100); }
    boolean bajar() { return p.getBoolean("bajar", true); }
    boolean subtitulos() { return p.getBoolean("subtitulos", true); }

    private static String mes() { return new SimpleDateFormat("yyyy-MM", Locale.US).format(new Date()); }
    long segundos() { return mes().equals(p.getString("usoMes", "")) ? p.getLong("usoSeg", 0) : 0; }
    void sumar(long seg) { p.edit().putLong("usoSeg", segundos() + seg).putString("usoMes", mes()).apply(); }
}
