package pe.doblador.app;

import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.PlaybackParams;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Reproduce la voz doblada sin descartar nada y baja el sonido de YouTube mientras habla. */
final class Voz extends Thread {
    private final LinkedBlockingQueue<byte[]> cola = new LinkedBlockingQueue<>();
    private final AudioManager am;
    private final Ajustes a;
    private final AudioFocusRequest foco;
    private volatile boolean activo = true, conFoco, cortar;
    private volatile int pendientes, hz = 24000;

    Voz(AudioManager am, Ajustes a) {
        super("voz");
        this.am = am;
        this.a = a;
        foco = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(atributos()).setOnAudioFocusChangeListener(c -> { if (c < 0) conFoco = false; }).build();
    }
    private static AudioAttributes atributos() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    }

    synchronized void sonar(byte[] pcm, int hz) { this.hz = hz; pendientes += pcm.length; cola.add(pcm); }
    /** Olvida la voz que falta por decir. */
    synchronized void cortar() { cola.clear(); pendientes = 0; cortar = true; }
    void detener() { activo = false; interrupt(); }

    @Override public void run() {
        AudioTrack t = null;
        int hzPista = 0;
        float vel = 1f;
        long ultima = 0;
        try {
            while (activo) {
                byte[] b = cola.poll(250, TimeUnit.MILLISECONDS);
                if (cortar) {                                          // pasó a otro video: se olvida lo anterior
                    cortar = false;
                    if (t != null) { t.pause(); t.flush(); t.play(); }
                }
                long ahora = SystemClock.elapsedRealtime();
                if (b == null) {
                    if (conFoco && ahora - ultima > 3500) soltar();   // devuelve el volumen a YouTube
                    continue;
                }
                synchronized (this) { pendientes = Math.max(0, pendientes - b.length); }
                if (t == null || hzPista != hz) {
                    if (t != null) t.release();
                    hzPista = hz;
                    t = new AudioTrack.Builder().setAudioAttributes(atributos())
                        .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(hz).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(Math.max(hz / 2, AudioTrack.getMinBufferSize(hz, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)))
                        .build();
                    // Suena con los primeros 60 ms en vez de esperar a que se llene la memoria.
                    if (Build.VERSION.SDK_INT >= 31) t.setStartThresholdInFrames(Math.max(1, hz * 60 / 1000));
                    t.play();
                    vel = 1f;
                }
                // YouTube recupera el sonido al darle play, así que se vuelve a pedir cuando haga falta.
                if (a.bajar() && !conFoco) conFoco = am.requestAudioFocus(foco) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
                else if (!a.bajar() && conFoco) soltar();
                t.setVolume(a.doblaje() / 100f);
                // Cuanto más atrasada va, más rápido habla, sin cambiar el tono.
                float atraso = (pendientes + b.length) / (hz * 2f);
                float quiero = atraso > 3 ? 1.4f : atraso > 1.5f ? 1.25f : atraso > 0.9f ? 1.15f : atraso < 0.4f ? 1f : vel;
                if (quiero != vel) {
                    vel = quiero;
                    t.setPlaybackParams(new PlaybackParams().setSpeed(vel).setPitch(1f));
                    if (BuildConfig.DEBUG) Log.i("Doblador", "atraso " + atraso + " velocidad " + vel);
                }
                // Por partes, para poder cortar o acelerar a mitad de un bloque largo.
                for (int i = 0, n = b.length & ~1; i < n && activo && !cortar; ) {
                    int k = t.write(b, i, Math.min(hz / 5 & ~1, n - i));
                    if (k <= 0) break;
                    i += k;
                }
                ultima = SystemClock.elapsedRealtime();
            }
        } catch (InterruptedException e) {
            // detener()
        } finally {
            soltar();
            if (t != null) { t.pause(); t.release(); }
        }
    }
    private void soltar() { am.abandonAudioFocusRequest(foco); conFoco = false; }
}
