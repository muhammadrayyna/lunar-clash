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

/** Atlas sprite Reyn: potongan dari lembar aset, tanpa latar. */
final class Atlas {
    private Bitmap bm;
    private final HashMap<String, int[]> map = new HashMap<>();
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    boolean ok;

    void load(Context c) {
        try {
            InputStream in = c.getAssets().open("reyn_atlas.png");
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inScaled = false;
            bm = BitmapFactory.decodeStream(in, null, o);
            in.close();
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open("reyn_atlas.txt")));
            String ln;
            while ((ln = r.readLine()) != null) {
                String[] p = ln.trim().split(" ");
                if (p.length == 5) {
                    map.put(p[0], new int[]{Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4])});
                }
            }
            r.close();
            ok = bm != null;
        } catch (Throwable e) {
            ok = false;
        }
    }

    boolean has(String n) {
        return ok && map.containsKey(n);
    }

    float w(String n) {
        int[] a = map.get(n);
        return a == null ? 0 : a[2];
    }

    float h(String n) {
        int[] a = map.get(n);
        return a == null ? 0 : a[3];
    }

    /** Gambar dengan titik jangkar di tengah-bawah. */
    void draw(Canvas c, String n, float ax, float ay, float sx, float sy, boolean flip, Paint p) {
        if (!ok) return;
        int[] a = map.get(n);
        if (a == null) return;
        src.set(a[0], a[1], a[0] + a[2], a[1] + a[3]);
        float w = a[2] * sx, h = a[3] * sy;
        dst.set(ax - w / 2f, ay - h, ax + w / 2f, ay);
        if (flip) {
            c.save();
            c.scale(-1f, 1f, ax, ay);
            c.drawBitmap(bm, src, dst, p);
            c.restore();
        } else {
            c.drawBitmap(bm, src, dst, p);
        }
    }

    /** Gambar dengan titik jangkar di tengah. */
    void drawCenter(Canvas c, String n, float cx, float cy, float sx, float sy, boolean flip, Paint p) {
        int[] a = map.get(n);
        if (a == null) return;
        draw(c, n, cx, cy + a[3] * sy / 2f, sx, sy, flip, p);
    }

    /** Gambar ke kotak tujuan (bagian src boleh dipotong: fraksi y0..y1). */
    void drawBox(Canvas c, String n, float x, float y, float w, float h, float fy0, float fy1, Paint p) {
        if (!ok) return;
        int[] a = map.get(n);
        if (a == null) return;
        src.set(a[0], a[1] + Math.round(a[3] * fy0), a[0] + a[2], a[1] + Math.round(a[3] * fy1));
        dst.set(x, y, x + w, y + h);
        c.drawBitmap(bm, src, dst, p);
    }
}
