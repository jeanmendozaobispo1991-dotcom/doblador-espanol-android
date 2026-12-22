package pe.doblador.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.FormBody;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Modo gratis: YouTube dentro de la aplicación, con subtítulos traducidos y la voz del celular. */
public class YoutubeActivity extends Activity {
    private static final Pattern VIDEO = Pattern.compile("(?:youtu\\.be/|[?&]v=|/shorts/|/live/|/embed/)([\\w-]{11})");
    private final ExecutorService red = Executors.newFixedThreadPool(2);
    private final OkHttpClient http = new OkHttpClient();
    private WebView web;
    private FrameLayout completa;
    private WebChromeClient.CustomViewCallback salir;
    private Button doblar;
    private TextView sub;
    private TextToSpeech tts;
    private volatile boolean hayVoz;
    private volatile String idioma;
    private boolean automatico;
    private String codigo;
    private Ajustes a;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        a = new Ajustes(this);
        idioma = a.idioma();
        setContentView(R.layout.youtube);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = findViewById(R.id.web);
        completa = findViewById(R.id.completa);
        doblar = findViewById(R.id.doblar);
        sub = findViewById(R.id.sub);
        codigo = "if(!window.__dbl){" + leer("pagina.js") + "\n(()=>{" + leer("android.js") + leer("comun.js") + leer("frases.js") + leer("youtube.js") + "\n})();}";
        doblar.setOnClickListener(v -> js("window.__dbl&&window.__dbl.alternar()"));
        tts = new TextToSpeech(this, r -> prepararVoz(r == TextToSpeech.SUCCESS));
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Puente(), "Puente");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String h = u.getHost() == null ? "" : u.getHost();
                if (!"https".equals(u.getScheme()) && !"http".equals(u.getScheme())) return true; // «abrir en la app»
                if (h.endsWith("youtube.com") || h.endsWith("youtu.be") || h.endsWith("google.com")) return false;
                if (r.isForMainFrame()) startActivity(new Intent(Intent.ACTION_VIEW, u));
                return true;
            }
            @Override public void onPageStarted(WebView v, String u, Bitmap f) { boton("Doblar este video", false); subtitulo(""); }
            @Override public void onPageFinished(WebView v, String u) { js(codigo); }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(ConsoleMessage m) { if (BuildConfig.DEBUG) Log.d("DobladorWeb", m.message()); return true; }
            @Override public void onShowCustomView(View v, CustomViewCallback c) {
                salir = c;
                completa.addView(v);
                completa.setVisibility(View.VISIBLE);
                pantallaCompleta(true);
            }
            @Override public void onHideCustomView() { salirCompleta(); }
        });
        cargar(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); cargar(i); }

    private void cargar(Intent i) {
        String t = Intent.ACTION_SEND.equals(i.getAction()) ? i.getStringExtra(Intent.EXTRA_TEXT) : null;
        Matcher m = VIDEO.matcher(t == null ? "" : t);
        automatico = m.find();                      // al compartir un video, se dobla solo
        web.loadUrl(BuildConfig.PAGINAS + (automatico ? "watch?v=" + m.group(1) : ""));
    }

    private String leer(String n) {
        try (InputStream s = getAssets().open(n)) {
            byte[] b = new byte[s.available()];
            int k = 0;
            while (k < b.length) { int r = s.read(b, k, b.length - k); if (r < 0) break; k += r; }
            return new String(b, StandardCharsets.UTF_8) + "\n";
        } catch (IOException e) { throw new IllegalStateException(e); }
    }
    private void js(String c) { web.evaluateJavascript(c, null); }
    private void desdeFondo(String c) { runOnUiThread(() -> { if (!isDestroyed()) js(c); }); }
    private void boton(String t, boolean activo) { doblar.setText(t); doblar.setEnabled(activo); doblar.setAlpha(activo ? 1 : .55f); }
    private void subtitulo(String t) { sub.setText(t); sub.setVisibility(t.isEmpty() ? View.GONE : View.VISIBLE); }

    private void pantallaCompleta(boolean si) {
        getWindow().getDecorView().setSystemUiVisibility(si ? View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY : getResources().getBoolean(R.bool.claro) ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR : 0);
    }
    private void salirCompleta() {
        completa.removeAllViews();
        completa.setVisibility(View.GONE);
        pantallaCompleta(false);
        if (salir != null) { salir.onCustomViewHidden(); salir = null; }
    }

    private void prepararVoz(boolean bien) {
        if (!bien || isDestroyed()) return;
        // En español se prefiere una voz latina.
        Locale[] op = idioma.equals("es") ? new Locale[]{new Locale("es", "PE"), new Locale("es", "MX"), new Locale("es", "US"), new Locale("es")} : new Locale[]{Locale.forLanguageTag(idioma)};
        int mejor = TextToSpeech.LANG_NOT_SUPPORTED;
        for (Locale l : op) { mejor = tts.isLanguageAvailable(l); if (mejor >= TextToSpeech.LANG_COUNTRY_AVAILABLE) { tts.setLanguage(l); break; } }
        if (mejor < TextToSpeech.LANG_COUNTRY_AVAILABLE) mejor = tts.setLanguage(Locale.forLanguageTag(idioma));
        hayVoz = mejor >= TextToSpeech.LANG_AVAILABLE;
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { desdeFondo("window.__voz&&__voz('start'," + id + ")"); }
            @Override public void onDone(String id) { desdeFondo("window.__voz&&__voz('end'," + id + ")"); }
            @Override public void onError(String id) { desdeFondo("window.__voz&&__voz('error'," + id + ")"); }
        });
    }

    /** Lo único que la página puede pedirle a la aplicación. */
    private final class Puente {
        @JavascriptInterface public String ajustes() {
            try { return new JSONObject().put("idioma", idioma).put("original", a.original()).put("doblaje", a.doblaje()).put("subtitulos", a.subtitulos()).toString(); }
            catch (JSONException e) { return "{}"; }
        }
        @JavascriptInterface public boolean hayVoz() { return hayVoz; }
        @JavascriptInterface public void hablar(int id, String t, float vel, float vol) {
            Bundle p = new Bundle();
            p.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, vol);
            if (BuildConfig.DEBUG) Log.i("Doblador", "voz " + vel + " " + t);
            tts.setSpeechRate(vel);
            if (tts.speak(t, TextToSpeech.QUEUE_FLUSH, p, String.valueOf(id)) != TextToSpeech.SUCCESS) desdeFondo("window.__voz&&__voz('error'," + id + ")");
        }
        @JavascriptInterface public void callar() { tts.stop(); }
        @JavascriptInterface public void estado(String e, String t) {
            Log.i("Doblador", "gratis: " + e + " " + t);
            runOnUiThread(() -> boton(t, !e.equals("sin-video")));
        }
        @JavascriptInterface public void subtitulo(String t) { runOnUiThread(() -> YoutubeActivity.this.subtitulo(t)); }
        @JavascriptInterface public void listo() {
            runOnUiThread(() -> { if (automatico) { automatico = false; js("window.__dbl.iniciar()"); } });
        }
        @JavascriptInterface public void traducir(int id, String textos, String de, String al) {
            red.execute(() -> {
                String r = "null";
                try { r = YoutubeActivity.this.traducir(new JSONArray(textos), de, al).toString(); }
                catch (IOException | JSONException | RuntimeException e) { Log.w("Doblador", "traductor: " + e); }
                desdeFondo("window.__trad&&__trad(" + id + "," + r.replace("\u2028", " ").replace("\u2029", " ") + ")");
            });
        }
    }

    private static String corto(String c) { return c.startsWith("zh") ? (c.matches("(?i).*(hant|tw|hk).*") ? "zh-TW" : "zh-CN") : c.split("-")[0]; }

    private String pedir(String q, String de, String al) throws IOException, JSONException {
        HttpUrl u = HttpUrl.get("https://translate.googleapis.com/translate_a/single?client=gtx&dt=t").newBuilder()
            .addQueryParameter("sl", corto(de)).addQueryParameter("tl", corto(al)).build();
        try (Response r = http.newCall(new Request.Builder().url(u).post(new FormBody.Builder().add("q", q).build()).build()).execute()) {
            if (!r.isSuccessful()) throw new IOException("HTTP " + r.code());
            JSONArray p = new JSONArray(r.body().string()).getJSONArray(0);
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < p.length(); i++) if (!p.getJSONArray(i).isNull(0)) s.append(p.getJSONArray(i).getString(0));
            return s.toString();
        }
    }
    private JSONArray traducir(JSONArray t, String de, String al) throws IOException, JSONException {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < t.length(); i++) s.append(i > 0 ? "\n" : "").append(t.getString(i).replaceAll("\\s+", " ").trim());
        String[] p = pedir(s.toString(), de, al).split("\n", -1);
        JSONArray r = new JSONArray();
        if (p.length == t.length()) for (String x : p) r.put(x.trim());
        else for (int i = 0; i < t.length(); i++) r.put(pedir(t.getString(i), de, al)); // no cuadró: una por una
        return r;
    }

    @Override public void onBackPressed() {
        if (completa.getVisibility() == View.VISIBLE) salirCompleta();
        else if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
    @Override protected void onPause() { js("window.__dbl&&window.__dbl.pausar()"); super.onPause(); }
    @Override protected void onStop() { web.onPause(); super.onStop(); }
    @Override protected void onStart() { super.onStart(); web.onResume(); }
    @Override protected void onDestroy() { tts.shutdown(); red.shutdownNow(); web.destroy(); super.onDestroy(); }
}
