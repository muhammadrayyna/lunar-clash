package app.lunar;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.HashMap;

/** Atlas sprite: tiap frame punya titik jangkar (ax, ay) tepat di telapak kaki. */
final class Atlas {
    private Bitmap bm;
    private final HashMap<String, int[]> map = new HashMap<>();
    private final HashMap<String, Float> mul = new HashMap<>();
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    boolean ok;

    void load(Context c) {
        load(c, "atlas.png", "atlas.txt");
    }

    void load(Context c, String png, String txt) {
        try {
            InputStream in = c.getAssets().open(png);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inScaled = false;
            bm = BitmapFactory.decodeStream(in, null, o);
            in.close();
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open(txt)));
            String ln;
            while ((ln = r.readLine()) != null) {
                String[] p = ln.trim().split(" ");
                if (p.length == 7 || p.length == 8) {
                    if (p.length == 8) mul.put(p[0], Float.parseFloat(p[7]));
                    int[] a = new int[6];
                    for (int i = 0; i < 6; i++) a[i] = Math.round(Float.parseFloat(p[i + 1]));
                    map.put(p[0], a);
                }
            }
            r.close();
            ok = bm != null;
        } catch (Throwable e) {
            ok = false;
        }
    }

    /** Lebar dan tinggi frame (piksel atlas), 0 bila tidak ada. */
    int w(String n) {
        int[] a = map.get(n);
        return a == null ? 0 : a[2];
    }

    int h(String n) {
        int[] a = map.get(n);
        return a == null ? 0 : a[3];
    }

    boolean has(String n) {
        return ok && map.containsKey(n);
    }

    /** Jarak dari jangkar ke ujung kanan sprite (piksel atlas). */
    float fwd(String n) {
        int[] a = map.get(n);
        return a == null ? 0 : a[2] - a[4];
    }

    /** Gambar dengan jangkar di (fx, fy); skala s; flip = menghadap kiri. */
    void draw(Canvas c, String n, float fx, float fy, float s, boolean flip, Paint p) {
        if (!ok) return;
        int[] a = map.get(n);
        if (a == null) return;
        src.set(a[0], a[1], a[0] + a[2], a[1] + a[3]);
        Float mm = mul.get(n);
        if (mm != null) s *= mm;
        dst.set(fx - a[4] * s, fy - a[5] * s, fx - a[4] * s + a[2] * s, fy - a[5] * s + a[3] * s);
        if (flip) {
            c.save();
            c.scale(-1f, 1f, fx, fy);
            c.drawBitmap(bm, src, dst, p);
            c.restore();
        } else {
            c.drawBitmap(bm, src, dst, p);
        }
    }

    /** Gambar ke kotak tujuan (untuk potret). */
    void drawBox(Canvas c, String n, float x, float y, float w, float h, Paint p) {
        if (!ok) return;
        int[] a = map.get(n);
        if (a == null) return;
        src.set(a[0], a[1], a[0] + a[2], a[1] + a[3]);
        dst.set(x, y, x + w, y + h);
        c.drawBitmap(bm, src, dst, p);
    }
}
