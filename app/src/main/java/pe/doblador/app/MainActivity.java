package pe.doblador.app;

import android.Manifest;
import android.annotation.SuppressLint;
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
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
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
import java.util.Map;
import java.util.function.IntConsumer;

public class MainActivity extends Activity {
    private static final int PERMISOS = 1, CAPTURA = 2;
    private Ajustes a;
    private EditText clave;
    private boolean ofrecioFlotante, hayTts;
    private TextToSpeech tts;

    @SuppressLint("ClickableViewAccessibility")
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        a = new Ajustes(this);
        setContentView(R.layout.principal);
        clave = findViewById(R.id.clave);
        clave.setText(a.clave());
        // Al deslizar, se suelta el campo de la clave; si no, la pantalla vuelve sola hacia él.
        findViewById(R.id.pantalla).setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_MOVE && clave.hasFocus()) {
                clave.clearFocus();
                getSystemService(InputMethodManager.class).hideSoftInputFromWindow(clave.getWindowToken(), 0);
            }
            return false;
        });
        findViewById(R.id.crear).setOnClickListener(v -> abrir(new Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))));
        findViewById(R.id.iniciar).setOnClickListener(v -> { if (ServicioDoblaje.activo) ServicioDoblaje.parar(this); else iniciar(); });
        findViewById(R.id.gratis).setOnClickListener(v -> startActivity(new Intent(this, YoutubeActivity.class)));
        findViewById(R.id.voz).setOnClickListener(v -> abrir(new Intent("com.android.settings.TTS_SETTINGS")));
        barra(R.id.original, R.id.tOriginal, "original", "Volumen original", a.original(), 0);
        barra(R.id.doblaje, R.id.tDoblaje, "doblaje", "Volumen del doblaje", a.doblaje(), 10);
        barra(R.id.tono, R.id.tTono, "tono", "Tono (menos es más grave)", a.tono(), 60);
        interruptor(R.id.bajar, "bajar", a.bajar());
        interruptor(R.id.subtitulos, "subtitulos", a.subtitulos());
        Map<String, String> apps = Apps.lista(getPackageManager(), getPackageName());
        String[] paquetes = apps.keySet().toArray(new String[0]);
        int cual = Arrays.asList(paquetes).indexOf(a.app());
        if (cual < 0) cual = Arrays.asList(paquetes).indexOf(Apps.NINGUNA);
        lista(findViewById(R.id.app), apps.values().toArray(new String[0]), cual, i -> a.p.edit().putString("app", paquetes[i]).apply());
        Spinner g = findViewById(R.id.vozGemini);
        lista(g, Ajustes.NOMBRES_GEMINI, Arrays.asList(Ajustes.VOCES_GEMINI).indexOf(a.vozGemini()), i -> a.p.edit().putString("vozGemini", Ajustes.VOCES_GEMINI[i]).apply());
        findViewById(R.id.probar).setOnClickListener(v -> probar());
        Spinner s = findViewById(R.id.idioma);
        s.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, Ajustes.NOMBRES));
        s.setSelection(Math.max(0, Arrays.asList(Ajustes.CODIGOS).indexOf(a.idioma())));
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> x, View v, int i, long id) { 
                if (Ajustes.CODIGOS[i].equals(a.idioma())) return;
                a.p.edit().putString("idioma", Ajustes.CODIGOS[i]).putString("voz", "").apply();
                llenarVoces();
            }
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

    @Override protected void onStart() {
        super.onStart();                        // se relee al volver, por si se descargaron voces nuevas
        tts = new TextToSpeech(this, r -> { hayTts = r == TextToSpeech.SUCCESS; if (tts != null) llenarVoces(); });
    }
    @Override protected void onStop() { tts.shutdown(); tts = null; hayTts = false; super.onStop(); }

    private void lista(Spinner s, String[] nombres, int elegida, IntConsumer alElegir) {
        s.setOnItemSelectedListener(null);
        s.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, nombres));
        s.setSelection(Math.max(0, elegida), false);
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> x, View v, int i, long id) { alElegir.accept(i); }
            @Override public void onNothingSelected(AdapterView<?> x) { }
        });
    }

    private void llenarVoces() {
        if (tts == null || !hayTts) return;
        List<Voice> l = VozCelular.lista(tts, a.idioma());
        String[] nombres = new String[l.size() + 1], claves = new String[l.size() + 1];
        nombres[0] = l.isEmpty() ? "La del celular" : "Automática";
        claves[0] = "";
        for (int i = 0; i < l.size(); i++) {
            Voice v = l.get(i);
            String pais = v.getLocale().getDisplayCountry(new Locale("es"));
            nombres[i + 1] = "Voz " + (i + 1) + (pais.isEmpty() ? "" : " · " + pais) + (v.isNetworkConnectionRequired() ? " · usa internet" : "") + (VozCelular.porDescargar(v) ? " · por descargar" : "");
            claves[i + 1] = VozCelular.raiz(v);
        }
        lista(findViewById(R.id.vozGratis), nombres, Arrays.asList(claves).indexOf(a.voz()), i -> {
            if (claves[i].equals(a.voz())) return;
            a.p.edit().putString("voz", claves[i]).apply();
            probar();                           // al elegirla, se escucha
        });
    }

    private void probar() {
        if (tts == null || !hayTts || !VozCelular.aplicar(tts, a.idioma(), a.voz())) { estado("Este celular no tiene voz en ese idioma. Descárgala con el enlace de abajo."); return; }
        if (BuildConfig.DEBUG && tts.getVoice() != null) android.util.Log.i("Doblador", "voz probada: " + tts.getVoice().getName());
        tts.setPitch(a.tono() / 100f);
        tts.speak(a.idioma().equals("es") ? "Hola, así va a sonar el doblaje de tus videos." : "1, 2, 3, 4, 5.", TextToSpeech.QUEUE_FLUSH, null, "prueba");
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
                .setMessage("Para verlos encima del video, activa «Mostrar sobre otras apps» para Doblador al español. Después vuelve y pulsa Iniciar doblaje.")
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
        Intent app = a.app().equals(Apps.NINGUNA) ? null : getPackageManager().getLaunchIntentForPackage(a.app());
        if (app != null) startActivity(app); else moveTaskToBack(true);
    }
}
