package pe.lector.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.speech.tts.Voice;
import android.text.Editable;
import android.text.InputType;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.util.Log;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

public class MainActivity extends Activity implements Lector.Avisos {
    private SharedPreferences p;
    private Lector lector;
    private EditText texto;
    private TextView estado, borrar;
    private Button leer, otro;
    private BackgroundColorSpan resalte;
    private final List<String> claves = new ArrayList<>();
    private String anterior;                 // para deshacer «Borrar», «Pegar» o un texto compartido
    private boolean propio, guardando, leerAlEstarListo;
    private int alto;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.principal);
        p = getSharedPreferences("ajustes", MODE_PRIVATE);
        texto = findViewById(R.id.texto);
        estado = findViewById(R.id.estado);
        borrar = findViewById(R.id.borrar);
        leer = findViewById(R.id.leer);
        otro = findViewById(R.id.otro);
        resalte = new BackgroundColorSpan(getColor(R.color.resalte));
        lector = new Lector(this, this);
        lector.voz = p.getString("voz", "");
        lector.clave = p.getString("clave", "");
        texto.setText(p.getString("texto", ""));
        texto.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) { }
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) { }
            @Override public void afterTextChanged(Editable e) {
                if (propio) return;
                if (!guardando) decir("");
                anterior = null;
                lector.detener();
                pintar();
            }
        });
        leer.setOnClickListener(v -> pulsar());
        otro.setOnClickListener(v -> { if (lector.estado() == Lector.Estado.LIBRE) guardar(); else lector.detener(); });
        findViewById(R.id.pegar).setOnClickListener(v -> pegar());
        borrar.setOnClickListener(v -> { if (anterior != null) { String x = anterior; cambiar(x); anterior = null; pintar(); } else cambiar(""); });
        barra(R.id.volumen, R.id.tVolumen, "volumen", "Volumen", 50, 300, 200, v -> lector.volumen(v / 100f));
        barra(R.id.velocidad, R.id.tVelocidad, "velocidad", "Velocidad", 50, 250, 100, v -> lector.velocidad = v / 100f);
        barra(R.id.tono, R.id.tTono, "tono", "Tono", 60, 150, 100, v -> lector.tono = v / 100f);
        // Con el teclado abierto se esconden los ajustes, para dejar lugar al texto.
        View raiz = findViewById(R.id.raiz);
        raiz.addOnLayoutChangeListener((v, l, t, r, bo, ol, ot, or, ob) -> {
            if (r - l != or - ol) alto = 0;
            alto = Math.max(alto, bo - t - v.getPaddingTop() - v.getPaddingBottom());
            int que = bo - t - v.getPaddingTop() - v.getPaddingBottom() < alto * 0.8 ? View.GONE : View.VISIBLE;
            View a = findViewById(R.id.ajustes);
            if (a.getVisibility() != que) v.post(() -> a.setVisibility(que));
        });
        voces();
        pintar();
        if (b == null) recibir(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); recibir(i); }
    @Override protected void onPause() { p.edit().putString("texto", texto.getText().toString()).apply(); super.onPause(); }
    @Override protected void onDestroy() { lector.cerrar(); super.onDestroy(); }

    /** Texto que llega desde otra aplicación: se pone y se lee de inmediato. */
    private void recibir(Intent i) {
        CharSequence t = Intent.ACTION_SEND.equals(i.getAction()) ? i.getCharSequenceExtra(Intent.EXTRA_TEXT)
            : Intent.ACTION_PROCESS_TEXT.equals(i.getAction()) ? i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT) : null;
        if (t == null || t.length() == 0) return;
        cambiar(t.toString());
        if (lector.listo || lector.voz.startsWith(Lector.GEMINI)) pulsar(); else leerAlEstarListo = true;
    }

    private void cambiar(String t) {
        lector.detener();
        String x = texto.getText().toString();
        propio = true;
        texto.setText(t);
        texto.setSelection(t.length());
        propio = false;
        anterior = x.trim().isEmpty() ? null : x;
        pintar();
    }

    private void pegar() {
        ClipData c = getSystemService(ClipboardManager.class).getPrimaryClip();
        CharSequence t = c == null || c.getItemCount() == 0 ? null : c.getItemAt(0).coerceToText(this);
        if (t == null || t.length() == 0) { decir("No hay ningún texto copiado."); return; }
        if (texto.getText().toString().trim().isEmpty()) { cambiar(t.toString()); return; }
        int a = Math.max(0, Math.min(texto.getSelectionStart(), texto.getSelectionEnd())), b = Math.max(0, Math.max(texto.getSelectionStart(), texto.getSelectionEnd()));
        texto.getText().replace(a, b, t.toString());   // si ya hay texto, se pega donde está el cursor
    }

    private void pulsar() {
        if (guardando) return;
        switch (lector.estado()) {
            case PREPARANDO: case LEYENDO: lector.pausar(); break;
            case PAUSA: lector.seguir(); break;
            default:
                String t = texto.getText().toString();
                if (t.trim().isEmpty()) { decir("Primero escribe o pega un texto."); texto.requestFocus(); return; }
                decir("");
                int a = texto.getSelectionStart(), b = texto.getSelectionEnd();
                getSystemService(InputMethodManager.class).hideSoftInputFromWindow(texto.getWindowToken(), 0);
                if (a != b && a >= 0) lector.leer(t, Math.min(a, b), Math.max(a, b));   // si hay algo seleccionado, solo eso
                else lector.leer(t, 0, t.length());
        }
    }

    // ---------- Avisos del lector ----------
    @Override public void estado(Lector.Estado e) { if (e == Lector.Estado.LIBRE) texto.getText().removeSpan(resalte); pintar(); }
    @Override public void rango(int a, int b) {
        Editable t = texto.getText();
        if (b > t.length()) return;
        t.setSpan(resalte, a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        texto.bringPointIntoView(a);
        if (BuildConfig.DEBUG) Log.i("Lector", "palabra " + a + " " + t.subSequence(a, b).toString().replace('\n', ' '));
    }
    @Override public void error(String m) { decir(m); }
    @Override public void voces() {
        List<String> nombres = new ArrayList<>();
        claves.clear();
        claves.add("");
        nombres.add("Automática (del celular)");
        if (lector.listo) {
            int n = 0;
            for (Voice v : VozCelular.lista(lector.tts, "es")) {
                String pais = v.getLocale().getDisplayCountry(new Locale("es"));
                nombres.add("Celular " + ++n + (pais.isEmpty() ? "" : " · " + pais) + (v.isNetworkConnectionRequired() ? " · usa internet" : "") + (VozCelular.porDescargar(v) ? " · por descargar" : ""));
                claves.add(VozCelular.raiz(v));
            }
        }
        for (int i = 0; i < GeminiVoz.VOCES.length; i++) { nombres.add("Gemini · " + GeminiVoz.NOMBRES[i]); claves.add(Lector.GEMINI + GeminiVoz.VOCES[i]); }
        Spinner s = findViewById(R.id.voz);
        s.setOnItemSelectedListener(null);
        s.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, nombres));
        s.setSelection(Math.max(0, claves.indexOf(lector.voz)), false);
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> x, View v, int i, long id) { elegir(claves.get(i)); }
            @Override public void onNothingSelected(AdapterView<?> x) { }
        });
        if (lector.listo && leerAlEstarListo) { leerAlEstarListo = false; pulsar(); }
    }

    private void elegir(String v) {
        if (v.equals(lector.voz)) return;
        if (v.startsWith(Lector.GEMINI) && lector.clave.isEmpty()) { pedirClave(v); return; }
        usar(v);
    }
    private void usar(String v) {
        lector.voz = v;
        p.edit().putString("voz", v).apply();
        decir("");
        lector.ajustar(true);
    }
    private void pedirClave(String v) {
        EditText c = new EditText(this);
        c.setHint("Pega aquí tu clave de Gemini");
        c.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        FrameLayout f = new FrameLayout(this);
        int m = Math.round(20 * getResources().getDisplayMetrics().density);
        f.setPadding(m, m / 2, m, 0);
        f.addView(c);
        new AlertDialog.Builder(this).setTitle("Voces de Gemini")
            .setMessage("Usan la misma clave que el doblador. Se guarda solo en este celular. El texto se envía a Google para leerlo.")
            .setView(f)
            .setPositiveButton("Guardar", (d, w) -> {
                String k = c.getText().toString().trim();
                if (k.isEmpty()) { voces(); return; }
                lector.clave = k;
                p.edit().putString("clave", k).apply();
                usar(v);
            })
            .setNeutralButton("Crear clave", (d, w) -> {
                voces();
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))); } catch (ActivityNotFoundException e) { decir("Abre aistudio.google.com/apikey en tu navegador."); }
            })
            .setNegativeButton("Cancelar", (d, w) -> voces()).setOnCancelListener(d -> voces()).show();
    }

    private void pintar() {
        Lector.Estado e = lector.estado();
        boolean libre = e == Lector.Estado.LIBRE;
        leer.setText(libre ? "Escuchar" : e == Lector.Estado.PAUSA ? "Seguir" : e == Lector.Estado.PREPARANDO ? "Preparando…" : "Pausar");
        otro.setText(libre ? "Guardar audio" : "Detener");
        leer.setEnabled(!guardando);
        otro.setEnabled(!guardando);
        leer.setAlpha(guardando ? .5f : 1);
        otro.setAlpha(guardando ? .5f : 1);
        borrar.setText(anterior != null ? "Deshacer" : "Borrar");
        if (e == Lector.Estado.LEYENDO) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private void decir(String t) { estado.setText(t); estado.setVisibility(t.isEmpty() ? View.GONE : View.VISIBLE); }

    private void barra(int id, int idTexto, String nombre, String rotulo, int min, int max, int normal, IntConsumer poner) {
        SeekBar s = findViewById(id);
        TextView t = findViewById(idTexto);
        int v = p.getInt(nombre, normal);
        s.setMin(min);
        s.setMax(max);
        s.setProgress(v);
        s.setContentDescription(rotulo);
        t.setText(rotulo + ": " + v + "%");
        poner.accept(v);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar x, int n, boolean u) {
                int k = Math.round(n / 5f) * 5;
                t.setText(rotulo + ": " + k + "%");
                poner.accept(k);
                p.edit().putInt(nombre, k).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar x) { }
            @Override public void onStopTrackingTouch(SeekBar x) { if (id != R.id.volumen) lector.ajustar(false); }
        });
    }

    // ---------- Guardar el audio en Música/Lector ----------
    private void guardar() {
        String t = texto.getText().toString();
        if (t.trim().isEmpty()) { decir("Primero escribe o pega un texto."); return; }
        guardando = true;
        pintar();
        decir("Creando el audio…");
        new Thread(() -> {
            Uri u = null;
            String falla = null;
            try {
                List<File> partes = lector.grabar(t, (i, n) -> runOnUiThread(() -> decir(n == 1 ? "Creando el audio…" : "Creando el audio: parte " + i + " de " + n)));
                ContentValues c = new ContentValues();
                c.put(MediaStore.Audio.Media.DISPLAY_NAME, "Lector " + new SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(new Date()) + ".m4a");
                c.put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4");
                c.put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/Lector");
                c.put(MediaStore.Audio.Media.IS_PENDING, 1);
                u = getContentResolver().insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c);
                if (u == null) throw new IOException("sin destino");
                try (ParcelFileDescriptor d = getContentResolver().openFileDescriptor(u, "rw")) { Audio.unir(partes, d.getFileDescriptor(), lector.volumen()); }
                c.clear();
                c.put(MediaStore.Audio.Media.IS_PENDING, 0);
                getContentResolver().update(u, c, null, null);
            } catch (IOException | InterruptedException | RuntimeException e) {
                Log.e("Lector", "guardar", e);
                if (u != null) getContentResolver().delete(u, null, null);
                falla = e instanceof GeminiVoz.Falla ? e.getMessage() : "No pude guardar el audio. Intenta otra vez.";
            }
            Uri listo = u;
            String m = falla;
            runOnUiThread(() -> { if (!isDestroyed()) guardado(listo, m); });
        }, "guardar").start();
    }
    private void guardado(Uri u, String falla) {
        guardando = false;
        pintar();
        if (falla != null) { decir(falla); return; }
        decir("");
        Log.i("Lector", "guardado " + u);
        if (isFinishing()) return;
        new AlertDialog.Builder(this).setTitle("Audio guardado").setMessage("Está en la carpeta Música/Lector de tu celular.")
            .setPositiveButton("Compartir", (d, w) -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("audio/mp4").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)))
            .setNegativeButton("Cerrar", null).show();
    }
}
