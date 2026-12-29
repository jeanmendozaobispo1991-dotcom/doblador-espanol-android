package pe.lector.app;

import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Pide a Gemini que lea un trozo de texto y devuelve el audio en formato WAV. */
final class GeminiVoz {
    static final String[] VOCES = {"Kore", "Aoede", "Leda", "Zephyr", "Sulafat", "Despina", "Puck", "Charon", "Fenrir", "Orus", "Algieba", "Iapetus"};
    static final String[] NOMBRES = {"Mujer 1 (Kore)", "Mujer 2 (Aoede)", "Mujer 3 (Leda)", "Mujer 4 (Zephyr)", "Mujer 5 (Sulafat)", "Mujer 6 (Despina)",
        "Hombre 1 (Puck)", "Hombre 2 (Charon)", "Hombre 3 (Fenrir)", "Hombre 4 (Orus)", "Hombre 5 (Algieba)", "Hombre 6 (Iapetus)"};
    private static final String[] MODELOS = {"gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts"};

    /** Mensaje listo para mostrar a la persona. */
    static final class Falla extends IOException { Falla(String m) { super(m); } }

    static byte[] leer(String clave, String voz, String texto) throws IOException, InterruptedException {
        String cuerpo;
        try {
            JSONObject hablar = new JSONObject().put("voiceConfig", new JSONObject().put("voice", voz));
            cuerpo = new JSONObject()
                .put("contents", new JSONArray().put(new JSONObject().put("role", "user").put("parts", new JSONArray().put(new JSONObject().put("text", texto)))))
                .put("generationConfig", new JSONObject().put("responseModalities", new JSONArray().put("AUDIO")).put("speechConfig", hablar)).toString();
        } catch (JSONException e) { throw new IllegalStateException(e); }
        int modelo = 0;
        for (int intento = 0; ; intento++) {
            HttpURLConnection c = (HttpURLConnection) new URL(BuildConfig.GEMINI + MODELOS[modelo] + ":generateContent").openConnection();
            int codigo;
            String r;
            try {
                c.setRequestMethod("POST");
                c.setConnectTimeout(15000);
                c.setReadTimeout(90000);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setRequestProperty("x-goog-api-key", clave);
                c.getOutputStream().write(cuerpo.getBytes(StandardCharsets.UTF_8));
                codigo = c.getResponseCode();
                r = texto(codigo < 400 ? c.getInputStream() : c.getErrorStream());
            } catch (IOException e) {
                if (intento < 2) { Thread.sleep(1000); continue; }
                throw new Falla("No pude conectar con Gemini. Revisa tu internet o elige una voz del celular.");
            } finally { c.disconnect(); }
            if (codigo == 200) {
                byte[] audio = audio(r);
                if (audio != null) return audio;
                if (intento < 2) continue;                       // a veces responde sin audio
                throw new Falla("Gemini no quiso leer una parte del texto. Prueba con una voz del celular.");
            }
            if (codigo == 404 && modelo + 1 < MODELOS.length) { modelo++; continue; }
            if (codigo >= 500 && intento < 2) { Thread.sleep(1500); continue; }
            if (codigo == 429) throw new Falla("Llegaste al límite de uso de Gemini. Espera un rato o elige una voz del celular.");
            if (codigo == 401 || codigo == 403 || r.contains("API_KEY") || r.contains("API key")) throw new Falla("Gemini rechazó la clave. Toca la voz otra vez para cambiarla.");
            throw new Falla("Gemini respondió con un error (" + codigo + "). Prueba con una voz del celular.");
        }
    }

    private static byte[] audio(String r) {
        try {
            JSONArray p = new JSONObject(r).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts");
            for (int i = 0; i < p.length(); i++) {
                JSONObject d = p.getJSONObject(i).optJSONObject("inlineData");
                if (d == null) continue;
                byte[] b = Base64.decode(d.getString("data"), Base64.DEFAULT);
                // Si llega sin cabecera, es sonido crudo a 24 kHz.
                return b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' ? b : Audio.wav(b, 24000);
            }
        } catch (JSONException e) { /* sin audio */ }
        return null;
    }
    private static String texto(InputStream s) throws IOException {
        if (s == null) return "";
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[65536];
        for (int n; (n = s.read(b)) > 0; ) o.write(b, 0, n);
        return o.toString("UTF-8");
    }
    private GeminiVoz() { }
}
