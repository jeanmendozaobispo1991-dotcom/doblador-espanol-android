package pe.doblador.tono;
import android.app.Activity;
import android.media.*;
import android.os.Bundle;
public class Tono extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        AudioAttributes at = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build();
        getSystemService(AudioManager.class).requestAudioFocus(new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(at).setOnAudioFocusChangeListener(c -> android.util.Log.i("Tono", "foco " + c)).build());
        short[] s = new short[44100];
        for (int i = 0; i < s.length; i++) s[i] = (short) (12000 * Math.sin(2 * Math.PI * 441 * i / 44100));
        AudioTrack t = new AudioTrack.Builder().setAudioAttributes(at).setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(88200)
            .setAudioFormat(new AudioFormat.Builder().setSampleRate(44100).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).build();
        t.write(s, 0, s.length); t.setLoopPoints(0, 44100, -1); t.play();
    }
}
