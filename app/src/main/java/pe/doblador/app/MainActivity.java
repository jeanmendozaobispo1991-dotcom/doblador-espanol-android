package pe.doblador.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int PERMISOS = 1, CAPTURA = 2;
    private Ajustes a;
    private EditText clave;
    private boolean ofrecioFlotante;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        a = new Ajustes(this);
        setContentView(R.layout.principal);
        clave = findViewById(R.id.clave);
        clave.setText(a.clave());
        findViewById(R.id.crear).setOnClickListener(v -> abrir(new Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))));
        findViewById(R.id.iniciar).setOnClickListener(v -> { if (ServicioDoblaje.activo) ServicioDoblaje.parar(this); else iniciar(); });
        findViewById(R.id.gratis).setOnClickListener(v -> startActivity(new Intent(this, YoutubeActivity.class)));
        findViewById(R.id.voz).setOnClickListener(v -> abrir(new Intent("com.android.settings.TTS_SETTINGS")));
        barra(R.id.original, R.id.tOriginal, "original", "Volumen original", a.original(), 0);
        barra(R.id.doblaje, R.id.tDoblaje, "doblaje", "Volumen del doblaje", a.doblaje(), 10);
        interruptor(R.id.bajar, "bajar", a.bajar());
        interruptor(R.id.subtitulos, "subtitulos", a.subtitulos());
        Spinner s = findViewById(R.id.idioma);
        s.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, Ajustes.NOMBRES));
        s.setSelection(Math.max(0, Arrays.asList(Ajustes.CODIGOS).indexOf(a.idioma())));
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> x, View v, int i, long id) { a.p.edit().putString("idioma", Ajustes.CODIGOS[i]).apply(); }
            @Override public void onNothingSelected(AdapterView<?> x) { }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        ServicioDoblaje.oyente = this::pintar;
        pintar();
    }
    @Override protected void onPause() {
        ServicioDoblaje.oyente = null;
        guardarClave();
        super.onPause();
    }

    private void guardarClave() { a.p.edit().putString("clave", clave.getText().toString().trim()).apply(); }

    private void pintar() {
        ((Button) findViewById(R.id.iniciar)).setText(ServicioDoblaje.activo ? "Detener doblaje" : "Iniciar doblaje");
        estado(ServicioDoblaje.estado);
        long min = Math.round(a.segundos() / 60.0);
        ((TextView) findViewById(R.id.uso)).setText(min == 0 ? "" : String.format(Locale.US, "Este mes con Gemini: %d min. Con plan de pago, unos $%.2f.", min, min * 0.037));
    }
    private void estado(String t) { ((TextView) findViewById(R.id.estado)).setText(t); }

    private void barra(int id, int idTexto, String nombre, String rotulo, int valor, int minimo) {
        SeekBar s = findViewById(id);
        TextView t = findViewById(idTexto);
        s.setMin(minimo);
        s.setProgress(valor);
        s.setContentDescription(rotulo);
        t.setText(rotulo + ": " + valor + "%");
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar x, int v, boolean u) { t.setText(rotulo + ": " + v + "%"); a.p.edit().putInt(nombre, v).apply(); }
            @Override public void onStartTrackingTouch(SeekBar x) { }
            @Override public void onStopTrackingTouch(SeekBar x) { }
        });
    }
    private void interruptor(int id, String nombre, boolean valor) {
        Switch s = findViewById(id);
        s.setChecked(valor);
        s.setOnCheckedChangeListener((x, v) -> a.p.edit().putBoolean(nombre, v).apply());
    }
    private void abrir(Intent i) {
        try { startActivity(i); } catch (ActivityNotFoundException e) { estado("No encontré una aplicación para abrir eso."); }
    }

    // ---------- Inicio del doblaje: clave, permisos, captura ----------
    private void iniciar() {
        guardarClave();
        if (a.clave().isEmpty()) { clave.requestFocus(); estado("Primero pega tu clave de Gemini."); return; }
        List<String> faltan = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) faltan.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33 && !a.p.getBoolean("pidioAvisos", false) && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            faltan.add(Manifest.permission.POST_NOTIFICATIONS);
            a.p.edit().putBoolean("pidioAvisos", true).apply();
        }
        if (!faltan.isEmpty()) { requestPermissions(faltan.toArray(new String[0]), PERMISOS); return; }
        if (!Settings.canDrawOverlays(this) && !ofrecioFlotante) {
            ofrecioFlotante = true;
            new AlertDialog.Builder(this)
                .setTitle("Botón y subtítulos flotantes")
                .setMessage("Para verlos encima de YouTube, activa «Mostrar sobre otras apps» para Doblador al español. Después vuelve y pulsa Iniciar doblaje.")
                .setPositiveButton("Activar", (d, w) -> abrir(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))))
                .setNegativeButton("Seguir sin ellos", (d, w) -> iniciar())
                .show();
            return;
        }
        MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
        // En Android 14+ se pide la pantalla completa: si se eligiera una sola app, no se oiría YouTube.
        startActivityForResult(Build.VERSION.SDK_INT >= 34 ? m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) : m.createScreenCaptureIntent(), CAPTURA);
    }

    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) iniciar();
        else estado("Sin el permiso de audio no puedo escuchar el video. Actívalo en los ajustes de la aplicación.");
    }

    @Override protected void onActivityResult(int c, int r, Intent datos) {
        if (c != CAPTURA) return;
        if (r != RESULT_OK || datos == null) { estado("Hace falta aceptar la captura para escuchar el video."); return; }
        startForegroundService(new Intent(this, ServicioDoblaje.class).putExtra("codigo", r).putExtra("datos", datos));
        Intent yt = getPackageManager().getLaunchIntentForPackage("com.google.android.youtube");
        if (yt != null) startActivity(yt);
    }
}
