package pe.doblador.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.TextView;

/** Botón para detener y subtítulos, encima de cualquier aplicación. Se usa desde el hilo principal. */
final class Flotante {
    private final Context c;
    private final WindowManager wm;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable borrar = () -> subtitulo("");
    private TextView boton, sub;

    Flotante(Context c, Runnable alTocar) {
        this.c = c;
        wm = c.getSystemService(WindowManager.class);
        if (Settings.canDrawOverlays(c)) crearBoton(alTocar);
    }
    private int dp(float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
    private WindowManager.LayoutParams ventana(int ancho, int extra) {
        return new WindowManager.LayoutParams(ancho, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | extra, PixelFormat.TRANSLUCENT);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void crearBoton(Runnable alTocar) {
        boton = new TextView(c);
        boton.setTextColor(Color.WHITE);
        boton.setTextSize(14);
        boton.setGravity(Gravity.CENTER);
        boton.setMinHeight(dp(48));
        boton.setPadding(dp(18), 0, dp(18), 0);
        boton.setBackgroundResource(R.drawable.pildora);
        WindowManager.LayoutParams p = ventana(WindowManager.LayoutParams.WRAP_CONTENT, 0);
        p.gravity = Gravity.TOP | Gravity.END;
        p.x = dp(12);
        p.y = dp(340);
        boton.setOnClickListener(v -> alTocar.run());
        int margen = ViewConfiguration.get(c).getScaledTouchSlop();
        float[] o = new float[4];
        boolean[] mueve = {false};
        boton.setOnTouchListener((v, e) -> {          // se puede arrastrar
            if (e.getAction() == MotionEvent.ACTION_DOWN) { o[0] = e.getRawX(); o[1] = e.getRawY(); o[2] = p.x; o[3] = p.y; mueve[0] = false; }
            else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                float dx = e.getRawX() - o[0], dy = e.getRawY() - o[1];
                if (Math.abs(dx) + Math.abs(dy) > margen) mueve[0] = true;
                if (mueve[0]) { p.x = Math.max(0, (int) (o[2] - dx)); p.y = Math.max(0, (int) (o[3] + dy)); wm.updateViewLayout(boton, p); }
            } else if (e.getAction() == MotionEvent.ACTION_UP && !mueve[0]) v.performClick();
            return true;
        });
        wm.addView(boton, p);
    }

    void estado(String t) {
        if (boton == null) return;
        boton.setText(t + "  ✕");
        boton.setContentDescription(t + ". Toca para detener el doblaje");
    }

    void subtitulo(String t) {
        h.removeCallbacks(borrar);
        if (t.isEmpty()) { if (sub != null) { wm.removeView(sub); sub = null; } return; }
        if (sub == null) {
            if (!Settings.canDrawOverlays(c)) return;
            sub = new TextView(c);
            sub.setTextColor(Color.WHITE);
            sub.setTextSize(17);
            sub.setGravity(Gravity.CENTER);
            sub.setBackgroundColor(0xCC000000);
            sub.setPadding(dp(12), dp(6), dp(12), dp(6));
            WindowManager.LayoutParams p = ventana(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
            p.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            p.y = dp(72);
            p.alpha = 0.8f;                            // Android exige transparencia para dejar pasar los toques
            wm.addView(sub, p);
        }
        sub.setMaxWidth(Math.min(c.getResources().getDisplayMetrics().widthPixels - dp(32), dp(620)));
        sub.setText(t);
        h.postDelayed(borrar, 6000);
    }

    void quitar() {
        subtitulo("");
        if (boton != null) { wm.removeView(boton); boton = null; }
    }
}
