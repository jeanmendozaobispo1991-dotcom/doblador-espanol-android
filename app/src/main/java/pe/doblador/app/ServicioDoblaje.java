package pe.doblador.app;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioPlaybackConfiguration;
import android.media.AudioRecord;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Escucha el audio del celular, lo manda a Gemini y reproduce el doblaje. */
public class ServicioDoblaje extends Service {
    static volatile boolean activo;
    static volatile String estado = "";
    static Runnable oyente;                     // la pantalla principal, si está abierta

    private static final String CANAL = "doblaje", PARAR = "parar";
    private final Handler principal = new Handler(Looper.getMainLooper());
    private HandlerThread hilo;
    private Handler red;
    private MediaProjection captura;
    private volatile Gemini gemini;
    private volatile boolean oyendo;
    private Voz voz;
    private Flotante flotante;
    private Ajustes a;
    private long inicio, tTexto;
    private String texto = "";

    static void parar(Context c) { c.startService(new Intent(c, ServicioDoblaje.class).setAction(PARAR)); }

    @Override public int onStartCommand(Intent i, int f, int id) {
        if (i == null || PARAR.equals(i.getAction())) { terminar(""); return START_NOT_STICKY; }
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CANAL, "Doblaje en curso", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, aviso("Conectando…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        if (activo) return START_NOT_STICKY;
        try { empezar(i.getIntExtra("codigo", 0), i.getParcelableExtra("datos")); }
        catch (RuntimeException e) { Log.e("Doblador", "inicio", e); terminar("Este celular no me dejó escuchar el audio. Intenta otra vez."); }
        return START_NOT_STICKY;
    }

    private Notification aviso(String t) {
        PendingIntent abrir = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent parar = PendingIntent.getService(this, 1, new Intent(this, ServicioDoblaje.class).setAction(PARAR), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CANAL).setSmallIcon(R.drawable.aviso).setContentTitle("Doblador al español").setContentText(t)
            .setContentIntent(abrir).setOngoing(true).addAction(new Notification.Action.Builder(null, "Detener", parar).build()).build();
    }

    private void poner(String t) {              // siempre en el hilo principal
        if (!activo) return;
        estado = t;
        flotante.estado(t);
        getSystemService(NotificationManager.class).notify(1, aviso(t));
        if (oyente != null) oyente.run();
    }

    @SuppressLint("MissingPermission")
    private void empezar(int codigo, Intent datos) {
        a = new Ajustes(this);
        activo = true;
        inicio = SystemClock.elapsedRealtime();
        flotante = new Flotante(this, () -> terminar(""));
        poner("Conectando…");

        captura = getSystemService(MediaProjectionManager.class).getMediaProjection(codigo, datos);
        captura.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { terminar("Android detuvo la captura. Pulsa Iniciar doblaje para seguir."); }
        }, principal);

        AudioRecord rec = new AudioRecord.Builder()
            .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
            .setBufferSizeInBytes(32000)
            .setAudioPlaybackCaptureConfig(new AudioPlaybackCaptureConfiguration.Builder(captura)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build())
            .build();                           // la voz usa otro tipo de audio, así que no se escucha a sí misma

        voz = new Voz(getSystemService(AudioManager.class), a);
        voz.start();
        getSystemService(AudioManager.class).registerAudioPlaybackCallback(cambios, principal);
        hilo = new HandlerThread("red");
        hilo.start();
        red = new Handler(hilo.getLooper());
        gemini = new Gemini(red, a.clave(), a.idioma(), a.vozGemini(), new Gemini.Avisos() {
            @Override public void audio(byte[] pcm, int hz) { voz.sonar(pcm, hz); }
            @Override public void texto(String t) { principal.post(() -> mostrar(t)); }
            @Override public void estado(String t) { principal.post(() -> poner(t)); }
            @Override public void error(String t) { principal.post(() -> terminar(t)); }
        });
        oyendo = true;
        rec.startRecording();
        Gemini g = gemini;
        new Thread(() -> escuchar(rec, g), "captura").start();
    }

    /** Cada video usa un reproductor nuevo; una pausa conserva el mismo. */
    private final AudioManager.AudioPlaybackCallback cambios = new AudioManager.AudioPlaybackCallback() {
        private final Set<Integer> conocidos = new HashSet<>();
        @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> l) {
            boolean nuevo = false, habia = !conocidos.isEmpty();
            for (AudioPlaybackConfiguration c : l) if (c.getAudioAttributes().getUsage() == AudioAttributes.USAGE_MEDIA) nuevo |= conocidos.add(c.hashCode());
            if (!nuevo || !habia || !activo || !a.cortar()) return;
            if (BuildConfig.DEBUG) Log.i("Doblador", "otro video");
            voz.cortar();
            texto = "";
            flotante.subtitulo("");
        }
    };

    private void escuchar(AudioRecord rec, Gemini g) {
        short[] m = new short[1600];            // 100 ms
        int silencio = 0;
        float nivel = 0;
        while (oyendo) {
            int n = 0;
            while (n < m.length && oyendo) {
                int k = rec.read(m, n, m.length - n);
                if (k <= 0) { principal.post(() -> terminar("Se cortó la captura de audio. Intenta otra vez.")); oyendo = false; break; }
                n += k;
            }
            if (!oyendo) break;
            int pico = 0;
            for (short x : m) pico = Math.max(pico, Math.abs(x));
            silencio = pico < 16 ? silencio + 1 : 0;
            if (silencio >= 60) continue;       // video en pausa: no se manda nada, así no se gasta
            // Al bajar YouTube, la captura también llega baja: aquí se le devuelve la fuerza.
            nivel = Math.max(pico, nivel * 0.98f);
            float gana = nivel < 60 ? 1 : Math.max(1, Math.min(8, 20000 / nivel));
            byte[] b = new byte[3200];
            for (int i = 0; i < 1600; i++) { int v = (int) (m[i] * gana); b[2 * i] = (byte) v; b[2 * i + 1] = (byte) (v >> 8); }
            red.post(() -> g.enviar(b));
        }
        rec.stop();
        rec.release();
    }

    private void mostrar(String t) {
        if (!activo || !a.subtitulos()) return;
        long ahora = SystemClock.elapsedRealtime();
        if (ahora - tTexto > 4000 || texto.length() > 130 || (texto.length() > 70 && texto.matches("(?s).*[.!?…,]\\s*$"))) texto = "";
        tTexto = ahora;
        texto = (texto + t).replaceAll("\\s+", " ");
        flotante.subtitulo(texto.trim());
    }

    private void terminar(String mensaje) {     // en el hilo principal
        if (activo) {
            activo = false;
            oyendo = false;
            if (gemini != null) { Gemini g = gemini; red.post(g::detener); hilo.quitSafely(); }
            getSystemService(AudioManager.class).unregisterAudioPlaybackCallback(cambios);
            if (voz != null) voz.detener();
            if (flotante != null) flotante.quitar();
            if (captura != null) captura.stop();
            a.sumar((SystemClock.elapsedRealtime() - inicio) / 1000);
            estado = mensaje;
            if (!mensaje.isEmpty()) Toast.makeText(this, mensaje, Toast.LENGTH_LONG).show();
            if (oyente != null) oyente.run();
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }
    @Override public void onDestroy() { if (activo) terminar(""); super.onDestroy(); }
    @Override public IBinder onBind(Intent i) { return null; }
}
