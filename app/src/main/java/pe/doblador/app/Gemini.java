package pe.doblador.app;

import android.os.Handler;
import android.util.Base64;
import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;
import org.json.JSONArray;
import org.json.JSONObject;

/** Conexión con Gemini Live Translate. Se reconecta sola y guarda el audio mientras tanto. Todo corre en el hilo de h. */
final class Gemini {
    interface Avisos { void audio(byte[] pcm, int hz); void texto(String t); void estado(String t); void error(String t); }

    private static final String[] MODELOS = {"gemini-4-live-translate", "gemini-3.5-live-translate-preview"};
    private static final Pattern HZ = Pattern.compile("rate=(\\d+)");
    private final OkHttpClient http = new OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).pingInterval(20, TimeUnit.SECONDS).build();
    private final Handler h;
    private final Avisos avisos;
    private final String clave, idioma;
    private String voz;                          // vacío = imitar a quien habla
    private final ArrayDeque<byte[]> cola = new ArrayDeque<>();
    private final Runnable reconectar = () -> { esperando = false; conectar(); };
    private WebSocket ws, nueva;
    private boolean activo = true, esperando;
    private int intentos, modelo;
    private long ultimo = System.currentTimeMillis();

    Gemini(Handler h, String clave, String idioma, String voz, Avisos avisos) { this.voz = voz; this.h = h; this.clave = clave; this.idioma = idioma; this.avisos = avisos; h.post(this::conectar); }

    void detener() {
        activo = false;
        h.removeCallbacks(reconectar);
        if (ws != null) ws.close(1000, null);
        if (nueva != null) nueva.cancel();
        ws = nueva = null;
        http.dispatcher().executorService().shutdown();
    }

    void enviar(byte[] pcm) {
        if (!activo) return;
        ultimo = System.currentTimeMillis();
        if (ws != null) { mandar(pcm); return; }
        cola.add(pcm);
        if (cola.size() > 100) cola.poll();              // hasta 10 segundos
        if (nueva == null && !esperando) conectar();
    }

    private void mandar(byte[] pcm) {
        // El Base64 no lleva caracteres que haya que escapar en JSON.
        ws.send("{\"realtimeInput\":{\"audio\":{\"mimeType\":\"audio/pcm;rate=16000\",\"data\":\"" + Base64.encodeToString(pcm, Base64.NO_WRAP) + "\"}}}");
    }

    private void conectar() {
        if (!activo) return;
        Request r;
        try { r = new Request.Builder().url(BuildConfig.SERVIDOR + "?key=" + android.net.Uri.encode(clave)).build(); }
        catch (IllegalArgumentException e) { fatal("La clave de Gemini no es válida."); return; }
        WebSocket w = http.newWebSocket(r, new WebSocketListener() {
            @Override public void onOpen(WebSocket s, Response x) { s.send(configuracion()); }
            @Override public void onMessage(WebSocket s, String t) { h.post(() -> recibir(s, t)); }
            @Override public void onMessage(WebSocket s, ByteString b) { String t = b.utf8(); h.post(() -> recibir(s, t)); }
            @Override public void onClosing(WebSocket s, int c, String m) { s.close(1000, null); h.post(() -> cerrada(s, m)); }
            @Override public void onFailure(WebSocket s, Throwable e, Response x) { h.post(() -> cerrada(s, "")); }
        });
        nueva = w;
        h.postDelayed(() -> { if (nueva == w) { w.cancel(); cerrada(w, ""); } }, 15000);
    }

    private String configuracion() {
        try {
            JSONObject g = new JSONObject()
                .put("responseModalities", new JSONArray().put("AUDIO"))
                .put("translationConfig", new JSONObject().put("targetLanguageCode", idioma).put("echoTargetLanguage", false));
            // El modelo anterior no deja elegir la voz.
            if (!voz.isEmpty() && modelo == 0) g.put("speechConfig", new JSONObject().put("voiceConfig", new JSONObject().put("prebuiltVoiceConfig", new JSONObject().put("voiceName", voz))));
            return new JSONObject().put("setup", new JSONObject().put("model", "models/" + MODELOS[modelo])
                .put("outputAudioTranscription", new JSONObject()).put("generationConfig", g)).toString();
        } catch (org.json.JSONException e) { throw new IllegalStateException(e); }
    }

    private void recibir(WebSocket s, String t) {
        if (!activo) return;
        JSONObject d;
        try { d = new JSONObject(t); } catch (org.json.JSONException e) { return; }
        if (d.has("setupComplete") && s == nueva) {
            WebSocket vieja = ws;
            ws = s; nueva = null;
            while (!cola.isEmpty()) mandar(cola.poll());
            if (vieja != null) h.postDelayed(() -> vieja.close(1000, null), 4000); // deja terminar la última frase
            avisos.estado(modelo == 0 ? "Doblando" : "Doblando (lento)");  // el modelo anterior tarda más
        }
        // Google avisa antes de cortar: se abre la conexión nueva sin soltar la actual.
        if (d.has("goAway") && s == ws && nueva == null) conectar();
        JSONObject c = d.optJSONObject("serverContent");
        if (c == null) return;
        JSONObject tr = c.optJSONObject("outputTranscription");
        if (tr != null && !tr.optString("text").isEmpty()) avisos.texto(tr.optString("text"));
        JSONObject turno = c.optJSONObject("modelTurn");
        JSONArray partes = turno == null ? null : turno.optJSONArray("parts");
        for (int i = 0; partes != null && i < partes.length(); i++) {
            JSONObject in = partes.optJSONObject(i).optJSONObject("inlineData");
            if (in == null) continue;
            Matcher m = HZ.matcher(in.optString("mimeType"));
            intentos = 0;
            avisos.audio(Base64.decode(in.optString("data"), Base64.DEFAULT), m.find() ? Integer.parseInt(m.group(1)) : 24000);
        }
    }

    private static boolean dice(String m, String exp) { return Pattern.compile(exp, Pattern.CASE_INSENSITIVE).matcher(m).find(); }

    private void cerrada(WebSocket s, String m) {
        boolean eraNueva = s == nueva, eraActual = s == ws;
        if (eraNueva) nueva = null;
        if (eraActual) ws = null;
        if (!activo || (!eraNueva && !eraActual)) return;
        if (dice(m, "api key|api_key|unauthenticated|permission")) { fatal("Gemini rechazó la clave. Revísala en la aplicación."); return; }
        if (dice(m, "quota|billing|resource_exhausted|credits")) { fatal("Llegaste al límite de uso de Gemini. Espera un rato o usa el modo gratis."); return; }
        if (dice(m, "location|region|country")) { fatal("Gemini no está disponible en tu ubicación."); return; }
        if (eraNueva && !voz.isEmpty() && dice(m, "voice|speech")) { voz = ""; conectar(); return; } // esa voz ya no existe
        if (eraNueva && dice(m, "not found|not supported") && modelo + 1 < MODELOS.length) { modelo++; conectar(); return; }
        if (ws != null || nueva != null || esperando) return;
        if (System.currentTimeMillis() - ultimo > 30000) { avisos.estado("En pausa"); return; } // vuelve cuando haya sonido
        if (++intentos > 6) { fatal("No pude conectar con Gemini. Revisa tu internet."); return; }
        avisos.estado("Reconectando…");
        esperando = true;
        h.postDelayed(reconectar, Math.min(8000, 500L << (intentos - 1)));
    }

    private void fatal(String t) { detener(); avisos.error(t); }
}
