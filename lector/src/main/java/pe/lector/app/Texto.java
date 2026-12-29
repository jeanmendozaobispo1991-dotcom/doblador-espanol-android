package pe.lector.app;

import java.util.ArrayList;
import java.util.List;

/** Divide un texto largo en trozos que terminan, si se puede, al final de una oración. */
final class Texto {
    /** Devuelve pares {inicio, fin} sobre el texto original. El primero es más corto para empezar antes. */
    static List<int[]> trozos(String t, int desde, int hasta, int primero, int maximo) {
        List<int[]> r = new ArrayList<>();
        int i = desde;
        while (i < hasta) {
            while (i < hasta && Character.isWhitespace(t.charAt(i))) i++;
            if (i >= hasta) break;
            int tope = Math.min(hasta, i + (r.isEmpty() ? primero : maximo));
            int f = tope;
            if (tope < hasta) {
                f = corte(t, i, tope, ".!?…\n。！？");
                if (f < 0) f = corte(t, i, tope, ",;:");
                if (f < 0) f = corte(t, i, tope, " \t");
                if (f < 0) f = Character.isHighSurrogate(t.charAt(tope - 1)) ? tope - 1 : tope;
            }
            boolean habla = false;                 // un trozo de puros signos no se manda a leer
            for (int k = i; k < f && !habla; k++) habla = Character.isLetterOrDigit(t.codePointAt(k));
            if (habla) r.add(new int[]{i, f});
            i = f;
        }
        return r;
    }
    private static int corte(String t, int i, int tope, String signos) {
        for (int k = tope - 1; k > i; k--)
            if (signos.indexOf(t.charAt(k)) >= 0 && (t.charAt(k) == '\n' || Character.isWhitespace(t.charAt(k)) || k + 1 >= t.length() || Character.isWhitespace(t.charAt(k + 1)))) return k + 1;
        return -1;
    }
    private Texto() { }
}
