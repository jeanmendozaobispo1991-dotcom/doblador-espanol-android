package pe.lector.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.media.audiofx.LoudnessEnhancer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Lee el texto con la voz del celular o con una de Gemini. Se usa desde el hilo principal. */
final class Lector {
    enum Estado { LIBRE, PREPARANDO, LEYENDO, PAUSA }
    interface Avisos { void estado(Estado e); void rango(int ini, int fin); void error(String m); void voces(); }
    interface Avance { void parte(int i, int total); }

    static final String GEMINI = "gemini:";
    private static final AudioAttributes TIPO = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService red = Executors.newFixedThreadPool(2), espera = Executors.newCachedThreadPool();
    private final Map<String, Future<File>> audios = new ConcurrentHashMap<>();
    private final Map<String, CountDownLatch> escrituras = new ConcurrentHashMap<>();
    private final Map<String, Boolean> escritas = new ConcurrentHashMap<>();
    private final Avisos avisos;
    private final AudioManager am;
    private final AudioFocusRequest foco;
    private final File carpeta;
    final TextToSpeech tts;
    boolean listo;

    String voz = "", clave = "";
    float velocidad = 1, tono = 1;
    private float volumen = 1;                 // 1 = normal; más de 1 refuerza la voz
    private final int sesion;
    private LoudnessEnhancer refuerzo;
    private Estado estado = Estado.LIBRE;
    private String texto = "";
    private int gen, pos, hasta;
    private List<int[]> partes;
    private MediaPlayer mp;

    Lector(Context c, Avisos avisos) {
        this.avisos = avisos;
        am = c.getSystemService(AudioManager.class);
        sesion = am.generateAudioSessionId();
        try { refuerzo = new LoudnessEnhancer(sesion); } catch (RuntimeException e) { Log.w("Lector", "sin refuerzo de volumen: " + e); }
        carpeta = new File(c.getCacheDir(), "voz");
        carpeta.mkdirs();
        File[] viejos = carpeta.listFiles();
        if (viejos != null) for (File f : viejos) f.delete();
        foco = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(TIPO).setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(x -> { if (x < 0) pausar(); }, h).build();
        tts = new TextToSpeech(c, r -> h.post(() -> { listo = r == TextToSpeech.SUCCESS; avisos.voces(); }));
        tts.setAudioAttributes(TIPO);
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            // El nombre de cada parte es «generación:inicio:esLaÚltima»; las que se guardan empiezan con «g».
            private void si(String id, java.util.function.Consumer<String[]> que) {
                String[] p = id.split(":");
                if (!id.startsWith("g")) h.post(() -> { if (Integer.parseInt(p[0]) == gen) que.accept(p); });
            }
            private void escrita(String id, boolean bien) { CountDownLatch l = escrituras.get(id); if (l != null) { escritas.put(id, bien); l.countDown(); } }
            @Override public void onStart(String id) { si(id, p -> { pos = Integer.parseInt(p[1]); poner(Estado.LEYENDO); }); }
            @Override public void onRangeStart(String id, int a, int b, int f) { si(id, p -> { int i = Integer.parseInt(p[1]); pos = i + a; avisos.rango(pos, i + b); }); }
            @Override public void onDone(String id) { escrita(id, true); si(id, p -> { if (p[2].equals("1")) terminar(); }); }
            @Override public void onError(String id) { onError(id, 0); }
            @Override public void onError(String id, int c) { escrita(id, false); si(id, p -> falla("La voz del celular no respondió. Prueba con otra voz.")); }
        });
    }

    /** Se nota al instante, aunque esté leyendo. */
    void volumen(float v) {
        volumen = v;
        if (refuerzo == null) return;
        try {
            refuerzo.setTargetGain(Math.round(2000 * (float) Math.log10(Math.max(1, v))));   // en centésimas de decibelio
            refuerzo.setEnabled(v > 1);
            if (BuildConfig.DEBUG) Log.i("Lector", "refuerzo " + refuerzo.getTargetGain() + " " + refuerzo.getEnabled());
        } catch (RuntimeException e) { Log.w("Lector", "refuerzo: " + e); }
    }
    float volumen() { return volumen; }
    private Bundle opciones() {
        Bundle b = new Bundle();
        b.putInt(TextToSpeech.Engine.KEY_PARAM_SESSION_ID, sesion);
        b.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, Math.min(1, volumen));
        return b;
    }

    Estado estado() { return estado; }
    private boolean conGemini() { return voz.startsWith(GEMINI); }
    private void poner(Estado e) { if (estado != e) { estado = e; if (BuildConfig.DEBUG) Log.i("Lector", "estado " + e + " en " + pos); avisos.estado(e); } }

    void leer(String t, int desde, int hasta) {
        callar();
        texto = t;
        this.hasta = hasta;
        pos = desde;
        partes = conGemini() ? Texto.trozos(t, desde, hasta, 250, 600) : Texto.trozos(t, desde, hasta, 1000, 1000);
        if (partes.isEmpty()) { terminar(); return; }
        am.requestAudioFocus(foco);
        poner(Estado.PREPARANDO);
        if (conGemini()) { tocar(0); return; }
        if (!preparar()) { falla("Este celular no tiene voz en español. Descárgala en Ajustes, en «Salida de texto a voz»."); return; }
        for (int i = 0; i < partes.size(); i++) {
            int[] p = partes.get(i);
            tts.speak(t.substring(p[0], p[1]), i == 0 ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, opciones(), gen + ":" + p[0] + ":" + (i == partes.size() - 1 ? 1 : 0));
        }
    }
    private boolean preparar() {
        if (!listo || !VozCelular.aplicar(tts, "es", voz)) return false;
        tts.setSpeechRate(velocidad);
        tts.setPitch(tono);
        return true;
    }

    // ---------- Gemini: pide cada parte por adelantado y las toca una tras otra ----------
    private Future<File> pedir(String t) {
        String v = voz.substring(GEMINI.length()), k = clave, id = v + "\n" + t;
        return audios.computeIfAbsent(id, x -> red.submit(() -> {
            try {
                File f = File.createTempFile("parte", ".wav", carpeta);
                Files.write(f.toPath(), GeminiVoz.leer(k, v, t));
                return f;
            } catch (IOException | InterruptedException | RuntimeException e) { audios.remove(id); throw e; }
        }));
    }
    private static File esperar(Future<File> f) throws IOException, InterruptedException {
        try { return f.get(); }
        catch (ExecutionException e) { throw e.getCause() instanceof GeminiVoz.Falla ? (GeminiVoz.Falla) e.getCause() : new IOException(e.getCause()); }
    }
    private void tocar(int i) {
        int g = gen;
        int[] p = partes.get(i);
        Future<File> f = pedir(texto.substring(p[0], p[1]));
        if (i + 1 < partes.size()) pedir(texto.substring(partes.get(i + 1)[0], partes.get(i + 1)[1]));
        if (!f.isDone()) poner(Estado.PREPARANDO);
        espera.execute(() -> {
            try { File a = esperar(f); h.post(() -> { if (g == gen) sonar(a, i); }); }
            catch (IOException e) { h.post(() -> { if (g == gen) falla(e instanceof GeminiVoz.Falla ? e.getMessage() : "No pude preparar la voz. Intenta otra vez."); }); }
            catch (InterruptedException e) { /* se cerró la aplicación */ }
        });
    }
    private void sonar(File a, int i) {
        int g = gen;
        int[] p = partes.get(i);
        mp = new MediaPlayer();
        try {
            mp.setAudioAttributes(TIPO);
            mp.setAudioSessionId(sesion);
            mp.setVolume(Math.min(1, volumen), Math.min(1, volumen));
            mp.setDataSource(a.getPath());
            mp.prepare();
            mp.setPlaybackParams(new PlaybackParams().setSpeed(velocidad).setPitch(tono));
        } catch (IOException | RuntimeException e) { falla("No pude reproducir la voz. Intenta otra vez."); return; }
        mp.setOnCompletionListener(x -> {
            if (g != gen) return;
            soltar();
            if (i + 1 < partes.size()) tocar(i + 1); else terminar();
        });
        mp.start();
        pos = p[0];
        poner(Estado.LEYENDO);
        avisos.rango(p[0], p[1]);
    }
    private void soltar() { if (mp != null) { mp.release(); mp = null; } }

    // ---------- Controles ----------
    void pausar() {
        if (estado != Estado.LEYENDO && estado != Estado.PREPARANDO) return;
        if (mp != null) mp.pause(); else { gen++; tts.stop(); }
        poner(Estado.PAUSA);
    }
    void seguir() {
        if (estado != Estado.PAUSA) return;
        if (mp != null) { am.requestAudioFocus(foco); mp.start(); poner(Estado.LEYENDO); }
        else leer(texto, pos, hasta);
    }
    /** Cambió la voz, la velocidad o el tono: sigue desde donde iba con lo nuevo. */
    void ajustar(boolean otraVoz) {
        if (estado == Estado.LIBRE) return;
        if (mp != null && !otraVoz) {
            boolean sonaba = mp.isPlaying();
            mp.setPlaybackParams(new PlaybackParams().setSpeed(velocidad).setPitch(tono));
            if (!sonaba) mp.pause();
            return;
        }
        if (estado == Estado.PAUSA) { soltar(); return; }     // seguir() lo leerá con lo nuevo
        leer(texto, pos, hasta);
    }
    void detener() { if (estado != Estado.LIBRE) { callar(); terminar(); } }
    private void callar() { gen++; tts.stop(); soltar(); }
    private void terminar() { am.abandonAudioFocusRequest(foco); poner(Estado.LIBRE); }
    private void falla(String m) { callar(); terminar(); avisos.error(m); }

    // ---------- Guardar: devuelve las partes en WAV. Se llama desde otro hilo ----------
    List<File> grabar(String t, Avance avance) throws IOException, InterruptedException {
        boolean g = conGemini();
        List<int[]> l = g ? Texto.trozos(t, 0, t.length(), 250, 600) : Texto.trozos(t, 0, t.length(), 1000, 1000);
        if (l.isEmpty()) throw new GeminiVoz.Falla("No hay nada que leer.");
        if (!g && !preparar()) throw new GeminiVoz.Falla("Este celular no tiene voz en español.");
        List<File> r = new ArrayList<>();
        for (int i = 0; i < l.size(); i++) {
            avance.parte(i + 1, l.size());
            String s = t.substring(l.get(i)[0], l.get(i)[1]);
            if (g) { r.add(esperar(pedir(s))); continue; }
            File f = File.createTempFile("grabar", ".wav", carpeta);
            String id = "g" + f.getName();
            CountDownLatch c = new CountDownLatch(1);
            escrituras.put(id, c);
            boolean bien = tts.synthesizeToFile(s, new Bundle(), f, id) == TextToSpeech.SUCCESS && c.await(120, TimeUnit.SECONDS) && Boolean.TRUE.equals(escritas.get(id));
            escrituras.remove(id);
            escritas.remove(id);
            if (!bien) throw new GeminiVoz.Falla("La voz del celular no pudo crear el audio. Prueba con otra voz.");
            r.add(f);
        }
        return r;
    }

    void cerrar() { callar(); if (refuerzo != null) refuerzo.release(); am.abandonAudioFocusRequest(foco); tts.shutdown(); red.shutdownNow(); espera.shutdownNow(); }
}
