package pe.doblador.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Ventana con las aplicaciones instaladas, para elegir cuál se va a doblar. */
final class Apps {
    static final String NINGUNA = "";
    // Las de video van primero; TikTok tiene dos nombres según el país.
    private static final List<String> PRIMERO = Arrays.asList("com.google.android.youtube", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
        "com.zhiliaoapp.musically.go", "com.instagram.android", "com.instagram.lite", "com.facebook.katana", "com.facebook.lite", "com.twitter.android", "tv.twitch.android.app", "com.android.chrome");

    private static final class App {
        final String paquete, nombre;
        final ResolveInfo info;
        App(ResolveInfo i, PackageManager pm) { info = i; paquete = i.activityInfo.packageName; nombre = i.loadLabel(pm).toString(); }
    }

    /** La última usada, luego las de video y después el resto por orden alfabético. */
    private static List<App> lista(Activity a, String ultima) {
        PackageManager pm = a.getPackageManager();
        List<App> r = new ArrayList<>();
        Set<String> vistas = new HashSet<>();
        vistas.add(a.getPackageName());
        for (ResolveInfo i : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0))
            if (vistas.add(i.activityInfo.packageName)) r.add(new App(i, pm));
        Collator orden = Collator.getInstance(new Locale("es"));
        r.sort((x, y) -> {
            int d = Integer.compare(puesto(x, ultima), puesto(y, ultima));
            return d != 0 ? d : orden.compare(x.nombre, y.nombre);
        });
        return r;
    }
    private static int puesto(App x, String ultima) {
        if (x.paquete.equals(ultima)) return -1;
        int i = PRIMERO.indexOf(x.paquete);
        return i < 0 ? PRIMERO.size() : i;
    }

    static void elegir(Activity a, String ultima, Consumer<String> alElegir) {
        List<App> apps = lista(a, ultima);
        PackageManager pm = a.getPackageManager();
        Map<String, Drawable> iconos = new HashMap<>();
        GridView g = (GridView) a.getLayoutInflater().inflate(R.layout.apps, null);
        g.setAdapter(new ArrayAdapter<App>(a, R.layout.una_app, apps) {
            @Override public View getView(int i, View v, ViewGroup p) {
                if (v == null) v = a.getLayoutInflater().inflate(R.layout.una_app, p, false);
                App x = apps.get(i);
                ((TextView) v.findViewById(R.id.nombre)).setText(x.nombre);
                ((ImageView) v.findViewById(R.id.icono)).setImageDrawable(iconos.computeIfAbsent(x.paquete, k -> x.info.loadIcon(pm)));
                return v;
            }
        });
        AlertDialog d = new AlertDialog.Builder(a).setTitle("¿Qué app quieres doblar?").setView(g)
            .setNeutralButton("La abro yo", (x, w) -> alElegir.accept(NINGUNA)).setNegativeButton("Cancelar", null).create();
        g.setOnItemClickListener((p, v, i, id) -> { d.dismiss(); alElegir.accept(apps.get(i).paquete); });
        d.show();
    }
    private Apps() { }
}
