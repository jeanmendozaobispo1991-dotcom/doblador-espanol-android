package pe.doblador.app;

import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.PlaybackParams;
import android.os.SystemClock;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Reproduce la voz doblada sin descartar nada y baja el sonido de YouTube mientras habla. */
final class Voz extends Thread {
    private final LinkedBlockingQueue<byte[]> cola = new LinkedBlockingQueue<>();
    private final AudioManager am;
    private final Ajustes a;
    private final AudioFocusRequest foco;
    private volatile boolean activo = true, conFoco;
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
    void detener() { activo = false; interrupt(); }

    @Override public void run() {
        AudioTrack t = null;
        int hzPista = 0;
        boolean rapido = false;
        long ultima = 0;
        try {
            while (activo) {
                byte[] b = cola.poll(500, TimeUnit.MILLISECONDS);
                long ahora = SystemClock.elapsedRealtime();
                if (b == null) {
                    if (conFoco && ahora - ultima > 3500) soltar();   // devuelve el volumen a YouTube
                    continue;
                }
                synchronized (this) { pendientes -= b.length; }
                if (t == null || hzPista != hz) {
                    if (t != null) t.release();
                    hzPista = hz;
                    t = new AudioTrack.Builder().setAudioAttributes(atributos())
                        .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(hz).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(Math.max(hz, AudioTrack.getMinBufferSize(hz, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)))
                        .build();
                    t.play();
                }
                // YouTube recupera el sonido al darle play, así que se vuelve a pedir cuando haga falta.
                if (a.bajar() && !conFoco) conFoco = am.requestAudioFocus(foco) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
                else if (!a.bajar() && conFoco) soltar();
                t.setVolume(a.doblaje() / 100f);
                boolean apurar = pendientes > hz * 2 * (rapido ? 1 : 5);  // más de 5 s acumulados
                if (apurar != rapido) { rapido = apurar; t.setPlaybackParams(new PlaybackParams().setSpeed(rapido ? 1.15f : 1f).setPitch(1f)); }
                t.write(b, 0, b.length & ~1);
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
