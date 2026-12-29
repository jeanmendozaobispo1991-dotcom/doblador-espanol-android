package pe.lector.app;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.List;

/** Lee archivos WAV y los une en un solo M4A, que se puede mandar por cualquier chat. */
final class Audio {
    static byte[] wav(byte[] pcm, int hz) {
        ByteBuffer b = ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + pcm.length).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
            .putInt(hz).putInt(hz * 2).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(pcm.length).put(pcm);
        return b.array();
    }

    private static final class Pcm { ByteBuffer datos; int hz, canales; }

    private static Pcm abrir(File f) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(f.toPath())).order(ByteOrder.LITTLE_ENDIAN);
        Pcm p = new Pcm();
        for (int i = 12; i + 8 <= b.limit(); ) {
            int id = b.getInt(i), largo = b.getInt(i + 4);
            if (id == 0x20746d66) { p.canales = b.getShort(i + 10); p.hz = b.getInt(i + 12); }            // "fmt "
            if (id == 0x61746164) {                                                                       // "data"
                int fin = largo < 0 ? b.limit() : (int) Math.min(b.limit(), (long) i + 8 + largo);
                b.position(i + 8).limit(fin - (fin - i - 8) % 2);
                p.datos = b.slice().order(ByteOrder.LITTLE_ENDIAN);
                break;
            }
            if (largo < 0) break;
            i += 8 + largo + (largo & 1);
        }
        if (p.datos == null || p.hz == 0) throw new IOException("audio ilegible");
        return p;
    }

    /** Sube el volumen y redondea los picos, para que no suene roto. */
    static short reforzar(short x, float ganancia) {
        if (ganancia == 1) return x;
        float y = x / 32768f * ganancia, a = Math.abs(y);
        if (a > 0.7f) y = Math.signum(y) * (0.7f + 0.29f * (float) Math.tanh((a - 0.7f) / 0.29f));
        return (short) (y * 32767);
    }

    static void unir(List<File> partes, FileDescriptor destino, float ganancia) throws IOException {
        MediaMuxer m = new MediaMuxer(destino, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        MediaCodec c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        try {
            Pcm p = abrir(partes.get(0));
            int hz = p.hz, canales = p.canales, siguiente = 1, pista = -1;
            MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, hz, canales);
            f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            f.setInteger(MediaFormat.KEY_BIT_RATE, 64000 * canales);
            f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
            c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            c.start();
            long bytes = 0;
            boolean fin = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (true) {
                int i = fin ? -1 : c.dequeueInputBuffer(10000);
                if (i >= 0) {
                    ByteBuffer e = c.getInputBuffer(i);
                    e.clear();
                    if (!p.datos.hasRemaining() && siguiente < partes.size()) {
                        p = abrir(partes.get(siguiente++));
                        if (p.hz != hz || p.canales != canales) throw new IOException("las partes no coinciden");
                    }
                    int n = Math.min(e.remaining(), p.datos.remaining()) & ~(2 * canales - 1);
                    ByteBuffer t = p.datos.duplicate();
                    t.limit(t.position() + n);
                    e.order(ByteOrder.LITTLE_ENDIAN);
                    t.order(ByteOrder.LITTLE_ENDIAN);
                    while (t.hasRemaining()) e.putShort(reforzar(t.getShort(), ganancia));
                    p.datos.position(n == 0 ? p.datos.limit() : p.datos.position() + n);
                    fin = !p.datos.hasRemaining() && siguiente >= partes.size();
                    c.queueInputBuffer(i, 0, n, bytes * 1000000L / (2L * canales * hz), fin ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                    bytes += n;
                }
                int o = c.dequeueOutputBuffer(info, 10000);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { pista = m.addTrack(c.getOutputFormat()); m.start(); }
                if (o < 0) continue;
                if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) m.writeSampleData(pista, c.getOutputBuffer(o), info);
                c.releaseOutputBuffer(o, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
            m.stop();
        } finally { c.release(); m.release(); }
    }
    private Audio() { }
}
