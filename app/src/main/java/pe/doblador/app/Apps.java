package pe.doblador.app;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Aplicaciones del celular que se pueden abrir para doblarlas. */
final class Apps {
    static final String NINGUNA = "";
    static final String YOUTUBE = "com.google.android.youtube";
    // Las de video van primero; TikTok tiene dos nombres según el país.
    private static final List<String> PRIMERO = Arrays.asList(YOUTUBE, "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
        "com.instagram.android", "com.facebook.katana", "com.twitter.android", "tv.twitch.android.app", "com.android.chrome");

    /** Paquete -> nombre, en el orden en que se muestran. */
    static Map<String, String> lista(PackageManager pm, String propio) {
        Map<String, String> todas = new LinkedHashMap<>(), r = new LinkedHashMap<>();
        for (ResolveInfo i : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0))
            if (!i.activityInfo.packageName.equals(propio)) todas.putIfAbsent(i.activityInfo.packageName, i.loadLabel(pm).toString());
        for (String p : PRIMERO) if (todas.containsKey(p)) r.put(p, todas.remove(p));
        r.put(NINGUNA, "Ninguna, la abro yo");
        List<Map.Entry<String, String>> resto = new ArrayList<>(todas.entrySet());
        Collator orden = Collator.getInstance(new Locale("es"));
        resto.sort((a, b) -> orden.compare(a.getValue(), b.getValue()));
        for (Map.Entry<String, String> e : resto) r.put(e.getKey(), e.getValue());
        return r;
    }
    private Apps() { }
}
