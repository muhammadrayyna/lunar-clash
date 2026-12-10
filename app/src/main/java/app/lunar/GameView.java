package app.lunar;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Layar game: judul, pertarungan, HUD, kontrol sentuh 9 tombol. */
public class GameView extends SurfaceView implements SurfaceHolder.Callback, Runnable {
    static final float VH = 900f;
    static final int TITLE = 0, PLAY = 1, EDIT = 2;
    static final int INTRO = 0, FIGHT = 1, KOWAIT = 2, MATCHEND = 3;
    static final float HUE = 190f;
    static final float STAGE_C = 1000f;
    static final float HOR = Fighter.GROUND - 170f;

    private final Atlas atlas = new Atlas();
    private final Atlas ui = new Atlas();
    private final Paint uiP = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    // tata letak kontrol yang bisa diubah: joystick, A, B, C, D, DASH, GUARD
    static final int CN = 8;
    // joystick, SERANG, LOMPAT, SKILL1, SKILL2, ULTIMATE, DASH, GUARD
    static final int[] CBIT = {0, Fighter.BA, Fighter.BJUMP, Fighter.BB, Fighter.BC, Fighter.BD, Fighter.BDASH, Fighter.BGUARD};
    static final String[] CNAME = {"JOYSTICK", "SERANG", "LOMPAT", "SKILL 1", "SKILL 2", "ULTIMATE", "DASH", "GUARD"};
    static final float[] CD0 = {0.40f, 0.30f, 0.18f, 0.19f, 0.19f, 0.22f, 0.18f, 0.16f};
    static final float[] DXR = {0.36f, 0.21f, 0.52f, 0.40f, 0.30f, 0.72f, 0.76f, 0.97f};   // jarak dari tepi (satuan tinggi layar)
    static final float[] DYF = {0.72f, 0.73f, 0.86f, 0.57f, 0.33f, 0.62f, 0.86f, 0.62f};
    private final float[] lx = new float[CN], ly = new float[CN], ls = new float[CN];
    private float lop = 0.85f;
    private boolean layCustom;
    private volatile int sel;
    private volatile int selPtr = -1;
    private float grabX, grabY;
    private int editFrom = TITLE;
    private volatile float joyX, joyY;
    private final Snd snd = new Snd();
    private final SharedPreferences prefs;
    private final Random rnd = new Random();
    private Thread thread;
    private volatile boolean running, surfaceOk;
    private int sw = 1, sh = 1;
    private float sc = 1f, viewW = 1600f, stageL, stageR;
    private int diff;
    private boolean soundOn;

    private int screen = TITLE, phase = INTRO, pt, round = 1, timer, hitstop, resultKind;
    private boolean paused;
    private float shake, flashScr, ultBanner;
    private int roundWinner = -1; // 0 p1, 1 p2, 2 seri
    private float lag1 = Fighter.MAXHP, lag2 = Fighter.MAXHP;
    private volatile int held;
    private final ConcurrentLinkedQueue<float[]> taps = new ConcurrentLinkedQueue<>();

    private final Fighter p1 = new Fighter(0);
    private final float[] hb = new float[4], hu = new float[4];

    static final class Btn {
        float x, y, w, h;
        int id;
    }

    static final class Proj {
        float x, yh, gz, vx;
        Fighter owner;
        int life;
    }

    static final class Fx {
        String n;
        float x, y, s0, s1;
        int life, max, idx;
        boolean flip, add;
        float rot;
    }

    static final class Part {
        float x, y, vx, vy, size;
        int life, max, color, type;
    }

    private final List<Proj> projs = new ArrayList<>();
    private final List<Part> parts = new ArrayList<>();
    private final List<Fx> fxs = new ArrayList<>();
    private final Paint[] fxAdd = new Paint[2], fxNorm = new Paint[2];
    private List<Btn> btns = new ArrayList<>();
    private final List<Btn> nextBtns = new ArrayList<>();
    private static final Fighter.Mv PROJ_MV = new Fighter.Mv();

    static {
        PROJ_MV.fr = new String[]{"cm2"};
        PROJ_MV.du = new int[]{1};
        PROJ_MV.act = new boolean[]{true};
        PROJ_MV.dmg = new float[]{70f};
        PROJ_MV.lunge = new float[]{0f};
        PROJ_MV.push = 8f;
        PROJ_MV.stunHit = 24;
        PROJ_MV.stunBlock = 14;
        PROJ_MV.hitstop = 6;
    }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint addP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path slot = new Path();
    private final Paint[] spr = new Paint[4]; // p1, p1 kilat, p2, p2 kilat
    private final Paint[] ghost = new Paint[2], prevP = new Paint[2];
    private float camX = STAGE_C, camZ = 1f, camKick;
    private Shader skyShader, moonShader, groundShader;
    private float[][] bld;
    private float[] stars;
    private final float[] ctlBuf = new float[27];

    GameView(Context c) {
        super(c);
        getHolder().addCallback(this);
        prefs = c.getSharedPreferences("lunar", Context.MODE_PRIVATE);
        diff = prefs.getInt("diff", 1);
        soundOn = prefs.getBoolean("sound", true);
        tp.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC));
        addP.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        p1.human = true;
        p1.opp = dummy;
        atlas.load(c);
        ui.load(c, "ui.png", "ui.txt");
        loadLayout();
        Fighter.atlas = atlas;
        for (int i = 0; i < 4; i++) spr[i] = mkSprPaint(i >= 2, (i & 1) == 1);
        for (int i = 0; i < 2; i++) {
            fxAdd[i] = mkSprPaint(i == 1, false);
            fxAdd[i].setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
            fxNorm[i] = mkSprPaint(i == 1, false);
            prevP[i] = mkSprPaint(i == 1, false);
            Paint g = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            float r = i == 0 ? 255f : 90f, gg = i == 0 ? 90f : 220f, b = i == 0 ? 120f : 255f;
            g.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(new float[]{0, 0, 0, 0, r, 0, 0, 0, 0, gg, 0, 0, 0, 0, b, 0, 0, 0, 1, 0})));
            g.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
            ghost[i] = g;
        }
        snd.init();
        applySound();
        initScenery();
        toTitle();
    }

    private Paint mkSprPaint(boolean hue, boolean flash) {
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        ColorMatrix cm = new ColorMatrix();
        if (hue) {
            double a = Math.toRadians(HUE);
            float cs = (float) Math.cos(a), sn = (float) Math.sin(a);
            cm.set(new float[]{
                    0.213f + cs * 0.787f - sn * 0.213f, 0.715f - cs * 0.715f - sn * 0.715f, 0.072f - cs * 0.072f + sn * 0.928f, 0, 0,
                    0.213f - cs * 0.213f + sn * 0.143f, 0.715f + cs * 0.285f + sn * 0.140f, 0.072f - cs * 0.072f - sn * 0.283f, 0, 0,
                    0.213f - cs * 0.213f - sn * 0.787f, 0.715f - cs * 0.715f + sn * 0.715f, 0.072f + cs * 0.928f + sn * 0.072f, 0, 0,
                    0, 0, 0, 1, 0});
        }
        if (flash) {
            cm.postConcat(new ColorMatrix(new float[]{1, 0, 0, 0, 110, 0, 1, 0, 0, 110, 0, 0, 1, 0, 110, 0, 0, 0, 1, 0}));
        }
        q.setColorFilter(new ColorMatrixColorFilter(cm));
        return q;
    }

    private void initScenery() {
        Random r = new Random(7);
        bld = new float[60][];
        float x;
        int n = 0;
        for (int layer = 0; layer < 2; layer++) {
            x = -500f;
            while (x < 3000f && n < 60) {
                float w = 90f + r.nextInt(130), h = (layer == 0 ? 220f : 140f) + r.nextInt(200);
                bld[n++] = new float[]{x, w, h, layer};
                x += w + (layer == 0 ? 10f : 20f);
            }
        }
        stars = new float[240];
        for (int i = 0; i < 80; i++) {
            stars[i * 3] = r.nextInt(2600);
            stars[i * 3 + 1] = r.nextInt(420);
            stars[i * 3 + 2] = 1f + r.nextFloat() * 2f;
        }
    }

    private void applySound() {
        snd.setVolumes(soundOn ? 1f : 0f, soundOn ? 0.55f : 0f);
    }

    // ===== siklus hidup =====
    void onHostResume() {
        snd.pauseMusic(false);
    }

    void onHostPause() {
        snd.pauseMusic(true);
        held = 0;
        if (screen == PLAY && phase != MATCHEND) paused = true;
    }

    void destroy() {
        snd.release();
    }

    boolean onBack() {
        if (screen == EDIT) {
            exitEdit();
            return true;
        }
        if (screen == PLAY) {
            if (phase != MATCHEND) paused = !paused;
            else toTitle();
            return true;
        }
        return false;
    }

    @Override
    public void surfaceCreated(SurfaceHolder h) {
        surfaceOk = true;
        running = true;
        thread = new Thread(this, "game");
        thread.start();
    }

    @Override
    public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) {
        sw = w;
        sh = hh;
        sc = hh / VH;
        viewW = w / sc;
        stageL = 0f;
        stageR = 5600f;
        makeShaders();
        if (!layCustom) defaultLayout();
        if (screen == TITLE) toTitle();
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder h) {
        running = false;
        surfaceOk = false;
        try {
            if (thread != null) thread.join(500);
        } catch (InterruptedException e) {
            // abaikan
        }
    }

    private void makeShaders() {
        skyShader = new LinearGradient(0, 0, 0, HOR, new int[]{0xFF0A0620, 0xFF2A1250, 0xFF6A2260}, null, Shader.TileMode.CLAMP);
        moonShader = new RadialGradient(viewW * 0.72f, 190f, 200f, new int[]{0xFFFFF4D6, 0x88FFB6A0, 0x00FFB6A0},
                new float[]{0.3f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        groundShader = new LinearGradient(0, HOR, 0, VH + 250f, 0xFF3A1238, 0xFF0A0414, Shader.TileMode.CLAMP);
    }

    @Override
    public void run() {
        long last = System.nanoTime();
        double acc = 0;
        while (running) {
            long now = System.nanoTime();
            acc += (now - last) / 1e9;
            last = now;
            if (acc > 0.1) acc = 0.1;
            while (acc >= 1.0 / 60.0) {
                try {
                    step();
                } catch (Throwable e) {
                    // lewati frame bermasalah
                }
                acc -= 1.0 / 60.0;
            }
            Canvas c = null;
            try {
                c = Build.VERSION.SDK_INT >= 26 ? getHolder().lockHardwareCanvas() : getHolder().lockCanvas();
                if (c != null) render(c);
            } catch (Throwable e) {
                // abaikan
            } finally {
                if (c != null) {
                    try {
                        getHolder().unlockCanvasAndPost(c);
                    } catch (Throwable e) {
                        // abaikan
                    }
                }
            }
            try {
                Thread.sleep(2);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    // ===== input =====
    // ===== tata letak kontrol =====
    private void defaultLayout() {
        float u = sh;
        for (int i = 0; i < CN; i++) {
            float x = i == 0 ? DXR[i] * u : sw - DXR[i] * u;
            lx[i] = x / sw;
            ly[i] = DYF[i];
            ls[i] = 1f;
        }
        lop = 0.85f;
    }

    private void loadLayout() {
        layCustom = prefs.getBoolean("lay2", false);
        if (layCustom) {
            for (int i = 0; i < CN; i++) {
                lx[i] = prefs.getFloat("nx" + i, 0.5f);
                ly[i] = prefs.getFloat("ny" + i, 0.5f);
                ls[i] = prefs.getFloat("ns" + i, 1f);
            }
            lop = prefs.getFloat("nop", 0.85f);
        } else {
            defaultLayout();
        }
    }

    private void saveLayout() {
        SharedPreferences.Editor ed = prefs.edit();
        ed.putBoolean("lay2", layCustom);
        for (int i = 0; i < CN; i++) {
            ed.putFloat("nx" + i, lx[i]);
            ed.putFloat("ny" + i, ly[i]);
            ed.putFloat("ns" + i, ls[i]);
        }
        ed.putFloat("nop", lop);
        ed.apply();
    }

    private void enterEdit() {
        editFrom = screen;
        screen = EDIT;
        sel = 0;
        selPtr = -1;
        held = 0;
    }

    private void exitEdit() {
        saveLayout();
        screen = editFrom;
        held = 0;
        selPtr = -1;
    }

    /** Posisi kontrol dalam piksel layar: [x, y, radius] x CN. */
    private float[] ctl() {
        float[] c = ctlBuf;
        for (int i = 0; i < CN; i++) set(c, i, lx[i] * sw, ly[i] * sh, CD0[i] * ls[i] * sh * 0.5f);
        return c;
    }

    private static void set(float[] c, int k, float x, float y, float r) {
        c[k * 3] = x;
        c[k * 3 + 1] = y;
        c[k * 3 + 2] = r;
    }

    private boolean onBtnRect(float x, float y) {
        for (Btn b : btns) {
            if (x >= b.x && x <= b.x + b.w && y >= b.y && y <= b.y + b.h) return true;
        }
        return false;
    }

    private void editTouch(MotionEvent e) {
        int act = e.getActionMasked();
        int ai = e.getActionIndex();
        float[] c = ctl();
        if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_POINTER_DOWN) {
            float x = e.getX(ai), y = e.getY(ai);
            taps.add(new float[]{x, y});
            if (selPtr < 0 && !onBtnRect(x, y)) {
                int best = -1;
                float bs = 1e9f;
                for (int k = 0; k < CN; k++) {
                    float d = (float) Math.hypot(x - c[k * 3], y - c[k * 3 + 1]);
                    float sc2 = d / (c[k * 3 + 2] * 1.15f);
                    if (sc2 < 1f && sc2 < bs) {
                        bs = sc2;
                        best = k;
                    }
                }
                if (best >= 0) {
                    sel = best;
                    selPtr = e.getPointerId(ai);
                    grabX = c[best * 3] - x;
                    grabY = c[best * 3 + 1] - y;
                }
            }
        } else if (act == MotionEvent.ACTION_MOVE && selPtr >= 0) {
            int pi = e.findPointerIndex(selPtr);
            if (pi >= 0) {
                int k = sel;
                float r = c[k * 3 + 2];
                float nx = Math.max(r * 0.6f, Math.min(sw - r * 0.6f, e.getX(pi) + grabX));
                float ny = Math.max(r * 0.6f, Math.min(sh - r * 0.6f, e.getY(pi) + grabY));
                lx[k] = nx / sw;
                ly[k] = ny / sh;
                layCustom = true;
            }
        } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL || act == MotionEvent.ACTION_POINTER_UP) {
            if (act != MotionEvent.ACTION_POINTER_UP || e.getPointerId(ai) == selPtr) selPtr = -1;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (screen == EDIT) {
            editTouch(e);
            return true;
        }
        int act = e.getActionMasked();
        int ai = e.getActionIndex();
        if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_POINTER_DOWN) {
            taps.add(new float[]{e.getX(ai), e.getY(ai)});
        }
        float[] c = ctl();
        int mask = 0;
        float jx = 0f, jy = 0f;
        if (act != MotionEvent.ACTION_UP && act != MotionEvent.ACTION_CANCEL) {
            for (int i = 0; i < e.getPointerCount(); i++) {
                if (act == MotionEvent.ACTION_POINTER_UP && i == ai) continue;
                float x = e.getX(i), y = e.getY(i);
                int best = -1;
                float bs = 1e9f;
                for (int k = 0; k < CN; k++) {
                    float dx = x - c[k * 3], dy = y - c[k * 3 + 1];
                    float d = (float) Math.sqrt(dx * dx + dy * dy);
                    float cap = c[k * 3 + 2] * (k == 0 ? 2.0f : 1.35f);
                    float scr = d / cap;
                    if (scr < 1f && scr < bs) {
                        bs = scr;
                        best = k;
                    }
                }
                if (best == 0) {
                    float r = c[2];
                    float dx = x - c[0], dy = y - c[1];
                    if (dx < -0.22f * r) mask |= Fighter.BL;
                    if (dx > 0.22f * r) mask |= Fighter.BR;
                    if (dy < -0.35f * r) mask |= Fighter.BU;
                    if (dy > 0.35f * r) mask |= Fighter.BDN;
                    jx = Math.max(-1f, Math.min(1f, dx / r));
                    jy = Math.max(-1f, Math.min(1f, dy / r));
                } else if (best > 0) {
                    mask |= CBIT[best];
                }
            }
        }
        joyX = jx;
        joyY = jy;
        held = mask;
        return true;
    }

    private void processTaps() {
        float[] t;
        while ((t = taps.poll()) != null) {
            for (Btn b : btns) {
                if (t[0] >= b.x && t[0] <= b.x + b.w && t[1] >= b.y && t[1] <= b.y + b.h) {
                    onBtn(b.id);
                    break;
                }
            }
        }
    }

    private void onBtn(int id) {
        snd.play(Snd.CLICK);
        switch (id) {
            case 1:
                startMatch();
                break;
            case 2:
                diff = (diff + 1) % 3;
                prefs.edit().putInt("diff", diff).apply();
                break;
            case 3:
                soundOn = !soundOn;
                prefs.edit().putBoolean("sound", soundOn).apply();
                applySound();
                break;
            case 4:
            case 24:
                enterEdit();
                break;
            case 30:
                ls[sel] = Math.max(0.6f, ls[sel] - 0.1f);
                layCustom = true;
                break;
            case 31:
                ls[sel] = Math.min(1.8f, ls[sel] + 0.1f);
                layCustom = true;
                break;
            case 32:
                lop = Math.max(0.2f, lop - 0.1f);
                layCustom = true;
                break;
            case 33:
                lop = Math.min(1f, lop + 0.1f);
                layCustom = true;
                break;
            case 34:
                layCustom = false;
                defaultLayout();
                prefs.edit().putBoolean("lay2", false).apply();
                break;
            case 35:
                exitEdit();
                break;
            case 20:
                paused = true;
                held = 0;
                break;
            case 21:
                paused = false;
                break;
            case 22:
                startMatch();
                break;
            case 23:
                toTitle();
                break;
            default:
                break;
        }
    }

    // ===== alur misi (wave) =====
    static final float[] ARENA = {1700f, 3300f, 4900f};
    static final int WAVES = 3;
    private final List<Fighter> foes = new ArrayList<>();
    private final Fighter dummy = new Fighter(1);
    private Fighter tgt, tgtPrev;
    private int tgtT, wave, spawnLeft, spawnT, bannerT, goT, spawnN;
    private boolean inFight, bossWave;
    private String banner = "";

    private float half() {
        return viewW / (2f * camZ);
    }

    private Fighter newFoe(boolean boss) {
        Fighter e = new Fighter(1);
        e.human = false;
        e.boss = boss;
        e.maxhp = boss ? 1500f + diff * 300f : 260f + diff * 50f + wave * 40f;
        e.dmgMul = boss ? 0.65f + 0.1f * diff : 0.35f + 0.1f * diff;
        e.sz = boss ? 1.3f : 1f;
        int id = 1;
        for (; id < 7; id++) {
            boolean used = false;
            for (Fighter o : foes) if (o.id == id) used = true;
            if (!used) break;
        }
        e.id = id;
        e.opp = p1;
        return e;
    }

    private void toTitle() {
        screen = TITLE;
        paused = false;
        projs.clear();
        parts.clear();
        fxs.clear();
        foes.clear();
        inFight = false;
        wave = 0;
        tgt = tgtPrev = null;
        p1.maxhp = Fighter.MAXHP;
        p1.human = true;
        p1.reset(820f, 0f, 1);
        Fighter e = newFoe(false);
        e.reset(1130f, 10f, -1);
        foes.add(e);
        p1.opp = e;
        held = 0;
        camX = 975f;
        camZ = 1f;
        camKick = 0f;
        updateCam(true);
    }

    private void startMatch() {
        screen = PLAY;
        paused = false;
        startRound();
    }

    private void startRound() {
        foes.clear();
        projs.clear();
        parts.clear();
        fxs.clear();
        p1.maxhp = Fighter.MAXHP;
        p1.human = true;
        p1.reset(500f, 0f, 1);
        p1.meter = 0f;
        dummy.reset(1500f, 0f, -1);
        p1.opp = dummy;
        wave = 0;
        inFight = false;
        spawnLeft = 0;
        spawnN = 0;
        tgt = tgtPrev = null;
        bannerT = 0;
        goT = 0;
        phase = INTRO;
        pt = 0;
        hitstop = 0;
        shake = 0;
        lag1 = lag2 = Fighter.MAXHP;
        roundWinner = -1;
        ultBanner = 0;
        held = 0;
        camKick = 0f;
        camX = 500f;
        camZ = 1f;
        updateCam(true);
    }

    private void updateCam(boolean snap) {
        float hf = viewW / (2f * camZ);
        float tx;
        if (screen == TITLE) tx = 975f;
        else if (inFight && wave < WAVES) tx = ARENA[wave];
        else tx = p1.x + p1.face * 140f;
        float lo = stageL + hf;
        float hi = stageR - hf;
        if (!inFight && wave < WAVES && screen != TITLE) hi = Math.min(hi, ARENA[wave]);
        if (lo > hi) lo = hi = (stageL + stageR) / 2f;
        tx = Math.max(lo, Math.min(hi, tx));
        if (snap) camX = tx;
        else camX += (tx - camX) * (inFight ? 0.07f : 0.12f);
        camKick *= 0.88f;
    }

    private float[] camNow() {
        float z = camZ * (1f + camKick);
        float hf = viewW / (2f * z);
        float lo = stageL - 100f + hf, hi = stageR + 100f - hf;
        float x = lo > hi ? (stageL + stageR) / 2f : Math.max(lo, Math.min(hi, camX));
        return new float[]{x, z};
    }

    private void tickFoes(boolean live) {
        for (Fighter f : foes) {
            if (!live) f.input(0);
            f.tick();
        }
    }

    private void step() {
        processTaps();
        if (screen == EDIT) return;
        if (shake > 0) shake = Math.max(0, shake - 0.8f);
        if (flashScr > 0) flashScr = Math.max(0, flashScr - 0.06f);
        if (ultBanner > 0) ultBanner--;
        if (screen == TITLE) {
            p1.input(0);
            p1.tick();
            tickFoes(false);
            updateCam(false);
            return;
        }
        if (paused) return;
        pt++;
        if (bannerT > 0) bannerT--;
        updateCam(false);
        stepFx();
        stepParts();
        switch (phase) {
            case INTRO:
                p1.input(0);
                p1.tick();
                if (pt >= 110) {
                    phase = FIGHT;
                    pt = 0;
                }
                break;
            case FIGHT:
                fightStep(held);
                break;
            case KOWAIT:
                if (pt < 80 && (pt & 1) == 1) break; // gerak lambat
                p1.input(0);
                p1.threat = false;
                p1.tick();
                for (Fighter f : foes) f.threat = false;
                tickFoes(false);
                stepProjs(false);
                limits();
                drain();
                if (pt >= 70 && roundWinner == 0 && p1.free()) p1.win();
                if (pt >= 190) endRound();
                break;
            default:
                p1.input(0);
                p1.tick();
                tickFoes(false);
                break;
        }
        lag1 += (Math.max(p1.hp, 0) - lag1) * (lag1 > p1.hp ? 0.03f : 1f);
        if (tgt != tgtPrev) {
            tgtPrev = tgt;
            if (tgt != null) lag2 = tgt.hp;
        }
        if (tgt != null) lag2 += (Math.max(tgt.hp, 0) - lag2) * (lag2 > tgt.hp ? 0.03f : 1f);
    }

    private int alive() {
        int n = 0;
        for (Fighter f : foes) if (f.hp > 0f) n++;
        return n;
    }

    private void startWave() {
        inFight = true;
        bossWave = wave == WAVES - 1;
        banner = bossWave ? "BOSS!" : "WAVE " + (wave + 1);
        bannerT = 90;
        spawnLeft = bossWave ? 3 : 3 + wave;
        spawnT = 20;
        spawnN = 0;
    }

    private void spawnEnemy() {
        boolean boss = bossWave && spawnN == 0;
        int side = spawnN % 2 == 0 ? 1 : -1;
        float x = ARENA[wave] + side * (half() + 120f);
        float z = Fighter.ZMIN + 20f + rnd.nextFloat() * (Fighter.ZMAX - Fighter.ZMIN - 40f);
        Fighter e = newFoe(boss);
        e.reset(x, z, side > 0 ? -1 : 1);
        foes.add(e);
        if (boss) tgt = e;
        spawnN++;
        spawnLeft--;
        spawnT = spawnN == 1 ? 20 : 110;
    }

    private void waveStep() {
        if (!inFight) {
            if (wave < WAVES && p1.x >= ARENA[wave] - 300f) startWave();
            else goT++;
        } else {
            if (spawnLeft > 0 && --spawnT <= 0 && alive() < 4) spawnEnemy();
            if (spawnLeft == 0 && alive() == 0) {
                inFight = false;
                wave++;
                goT = 0;
                hitstop = Math.max(hitstop, 8);
                if (wave >= WAVES) {
                    banner = "";
                    enterKO(0);
                } else {
                    banner = "CLEAR!";
                    bannerT = 80;
                    p1.hp = Math.min(p1.maxhp, p1.hp + 150f);
                }
            }
        }
    }

    private void assignAggro() {
        Fighter a = null, b = null;
        float da = 1e9f, db = 1e9f;
        for (Fighter f : foes) {
            f.aggro = f.boss;
            if (f.hp <= 0f || f.boss) continue;
            float d = Math.abs(f.x - p1.x) + Math.abs(f.gz - p1.gz) * 2f;
            if (d < da) {
                b = a;
                db = da;
                a = f;
                da = d;
            } else if (d < db) {
                b = f;
                db = d;
            }
        }
        if (a != null) a.aggro = true;
        if (b != null && !(a != null && a.boss)) b.aggro = true;
    }

    private void fightStep(int in1) {
        p1.input(in1);
        for (Fighter f : foes) f.input(f.hp <= 0f || f.state == Fighter.KO ? 0 : f.ai(f.boss ? 2 : diff));
        if (hitstop > 0) {
            hitstop--;
            return;
        }
        assignAggro();
        Fighter near = null;
        float bd = 1e9f;
        for (Fighter f : foes) {
            if (f.hp <= 0f) continue;
            float d = Math.abs(f.x - p1.x) + Math.abs(f.gz - p1.gz) * 2f;
            if (d < bd) {
                bd = d;
                near = f;
            }
        }
        p1.opp = near != null ? near : (p1.opp == null ? dummy : p1.opp);
        p1.canProj = true;
        for (Fighter f : foes) f.canProj = true;
        for (Proj j : projs) j.owner.canProj = false;
        p1.threat = threat(p1);
        for (Fighter f : foes) f.threat = threat(f);
        p1.tick();
        for (Fighter f : foes) f.tick();
        spawnProjs(p1);
        for (Fighter f : new ArrayList<Fighter>(foes)) spawnProjs(f);
        // uji semua dulu, baru terapkan (bisa saling kena)
        List<Fighter[]> hits = new ArrayList<>();
        for (Fighter f : foes) {
            if (test(p1, f)) hits.add(new Fighter[]{p1, f});
            if (test(f, p1)) hits.add(new Fighter[]{f, p1});
        }
        for (Fighter[] h : hits) apply(h[0], h[1]);
        stepProjs(true);
        waveStep();
        limits();
        drain();
        if (p1.comboT <= 0) p1.combo = 0;
        for (Fighter f : foes) if (f.comboT <= 0) f.combo = 0;
        if (tgt != null && !tgt.boss && --tgtT <= 0) tgt = null;
        for (int i = foes.size() - 1; i >= 0; i--) {
            Fighter f = foes.get(i);
            if (f.state == Fighter.KO && f.tick > 110) {
                if (tgt == f) tgt = null;
                foes.remove(i);
            }
        }
        if (p1.hp <= 0f && phase == FIGHT) enterKO(1);
    }

    private boolean threat(Fighter f) {
        if (f == p1) {
            for (Fighter o : foes) {
                if (o.state == Fighter.ATK && Math.abs(o.x - f.x) < 420f && Math.abs(o.gz - f.gz) < 80f && o.mv != Fighter.M_C) return true;
            }
        } else {
            Fighter o = p1;
            if (o.state == Fighter.ATK && Math.abs(o.x - f.x) < 420f && Math.abs(o.gz - f.gz) < 80f && o.mv != Fighter.M_C) return true;
        }
        for (Proj j : projs) {
            if (j.owner != f && (j.owner == p1) != (f == p1) && Math.abs(j.x - f.x) < 450f && (j.x - f.x) * j.vx < 0) return true;
        }
        return false;
    }

    private void enterKO(int winner) {
        phase = KOWAIT;
        pt = 0;
        roundWinner = winner;
        resultKind = 0;
        shake = 14f;
        flashScr = 0.6f;
    }

    private void endRound() {
        phase = MATCHEND;
        pt = 0;
    }

    private void spawnProjs(Fighter f) {
        if (!f.spawnProj) return;
        f.spawnProj = false;
        Proj j = new Proj();
        j.owner = f;
        j.x = f.x + f.face * 90f;
        j.gz = f.gz;
        j.yh = (f.y - f.gy()) - 170f * f.sz;
        j.vx = f.face * 13f;
        j.life = 90;
        projs.add(j);
        fx("vf4", j.x - f.face * 20f, GROUND_Y(j) , 0.8f, 1.3f, 9, f.face < 0, true, f.side);
    }

    private static float GROUND_Y(Proj j) {
        return Fighter.GROUND + j.gz + j.yh;
    }

    private void stepProjs(boolean live) {
        for (int i = projs.size() - 1; i >= 0; i--) {
            Proj j = projs.get(i);
            j.x += j.vx;
            j.life--;
            boolean dead = j.life <= 0 || j.x < stageL - 200f || j.x > stageR + 200f;
            if (live && !dead) {
                Fighter a = j.owner;
                List<Fighter> targets = new ArrayList<>();
                if (a == p1) targets.addAll(foes);
                else targets.add(p1);
                for (Fighter b : targets) {
                    if (b.hp <= 0f && b.state != Fighter.LAUNCH) continue;
                    if (Math.abs(b.gz - j.gz) > 60f) continue;
                    b.hurtBox(hu);
                    float jy = Fighter.GROUND + b.gz + j.yh;
                    if (j.x > hu[0] - 30f && j.x < hu[2] + 30f && jy > hu[1] - 40f && jy < hu[3] + 20f && b.hittable()) {
                        boolean blocked = b.canBlock();
                        b.takeHit(a, PROJ_MV, 0, blocked);
                        if (a == p1) {
                            tgt = b;
                            tgtT = 300;
                        }
                        contact(b.x - a.face * 20f, jy, blocked, 0.7f);
                        hitstop = Math.max(hitstop, blocked ? 4 : 6);
                        dead = true;
                        break;
                    }
                }
            }
            if (dead) projs.remove(i);
        }
    }

    /** Hitbox a dan hurtbox b dalam bidang kedalaman a. */
    private boolean test(Fighter a, Fighter b) {
        if (!a.attackActive() || !b.hittable() || b.hp <= 0f && b.state != Fighter.LAUNCH) return false;
        int f = a.frameIdx();
        if ((a.hitTgt[f] >> b.id & 1) != 0) return false;
        if (Math.abs(a.gz - b.gz) > 60f) return false;
        geom(a, b);
        return hb[0] < hu[2] && hb[2] > hu[0] && hb[1] < hu[3] && hb[3] > hu[1];
    }

    private void geom(Fighter a, Fighter b) {
        a.hitBox(hb);
        b.hurtBox(hu);
        float dz = b.gz - a.gz;
        hu[1] -= dz;
        hu[3] -= dz;
    }

    private void apply(Fighter a, Fighter b) {
        Fighter.Mv m = Fighter.MV[a.mv];
        int f = a.frameIdx();
        geom(a, b);
        boolean blocked = b.canBlock();
        float d = b.takeHit(a, m, f, blocked);
        a.hitMask |= 1 << f;
        a.hitTgt[f] |= 1 << b.id;
        hitstop = Math.max(hitstop, m.hitstop - (blocked ? 2 : 0));
        float cxp = (Math.max(hb[0], hu[0]) + Math.min(hb[2], hu[2])) / 2f;
        float cyp = (Math.max(hb[1], hu[1]) + Math.min(hb[3], hu[3])) / 2f + (b.gz - a.gz);
        contact(cxp, cyp, blocked, d > 80f ? 1.5f : 1f);
        if (a == p1) {
            tgt = b;
            tgtT = 300;
        }
        if (!blocked) {
            shake = Math.max(shake, Math.min(16f, 3f + d * 0.1f));
            camKick = Math.min(0.06f, camKick + 0.02f + d * 0.0003f);
        }
    }

    private void contact(float x, float y, boolean blocked, float big) {
        snd.play(blocked ? Snd.BLOCK : (big > 1.2f ? Snd.HIT2 : Snd.HIT));
        int n = blocked ? 8 : 14;
        for (int i = 0; i < n; i++) {
            Part q = new Part();
            double a = rnd.nextDouble() * Math.PI * 2;
            float s = (4f + rnd.nextFloat() * 10f) * big;
            q.x = x;
            q.y = y;
            q.vx = (float) Math.cos(a) * s;
            q.vy = (float) Math.sin(a) * s;
            q.life = q.max = 12 + rnd.nextInt(8);
            q.size = 3f + rnd.nextFloat() * 3f;
            q.type = 1;
            q.color = blocked ? 0xFF9FD8FF : (rnd.nextBoolean() ? 0xFFFFFFFF : 0xFFFF5A4A);
            parts.add(q);
        }
        if (blocked) {
            fx("vf9", x, y, 0.35f, 0.9f * big, 10, false, true, 1);
        } else {
            fx("vf8", x, y, 0.55f * big, 1.2f * big, 9, false, true, 0);
            fx("vf9", x, y, 0.4f * big, 1.1f * big, 12, false, true, 0);
            if (big > 1.2f) fx("vf5", x, y, 0.5f, 0.9f, 10, false, true, 0);
        }
    }

    private void slashFx(float x, float y, int face) {
        for (int k = 0; k < 2; k++) {
            Part q = new Part();
            double a = Math.toRadians((k == 0 ? -35 : 40) + rnd.nextInt(20));
            q.x = x;
            q.y = y;
            q.vx = (float) Math.cos(a) * face;
            q.vy = (float) Math.sin(a);
            q.size = 190f + rnd.nextInt(80);
            q.life = q.max = 8;
            q.type = 4;
            q.color = 0xFFFFFFFF;
            parts.add(q);
        }
    }

    private void dust(float x, float y, int n) {
        for (int i = 0; i < n; i++) {
            Part q = new Part();
            q.x = x + (rnd.nextFloat() - 0.5f) * 40f;
            q.y = y;
            q.vx = (rnd.nextFloat() - 0.5f) * 5f;
            q.vy = -rnd.nextFloat() * 2f;
            q.life = q.max = 18 + rnd.nextInt(10);
            q.size = 8f + rnd.nextFloat() * 8f;
            q.type = 0;
            q.color = 0xFFB89CC8;
            parts.add(q);
        }
    }

    private void drain() {
        List<Fighter> fs = new ArrayList<Fighter>(foes);
        fs.add(0, p1);
        for (Fighter f : fs) {
            for (int i = 0; i < f.nsfx; i++) {
                int id = f.sfx[i];
                snd.play(id);
                if (id == Snd.ULT) {
                    ultBanner = 70f;
                    flashScr = 0.8f;
                    shake = Math.max(shake, 8f);
                }
            }
            f.nsfx = 0;
            if (f.actStart >= 0) {
                int fi = f.actStart;
                f.actStart = -1;
                vfxAttack(f, fi);
            }
            if (f.landed) {
                f.landed = false;
                dust(f.x, f.gy(), 6);
            }
            if (f.state == Fighter.ATK && f.mv == Fighter.M_D && f.tick == 2) {
                fx("vf11", f.x, f.y - 180f, 1.2f, 1.7f, 36, false, true, f.side);
            }
            if (f.state == Fighter.DASH && f.tick == 1) {
                int mvd = f.backDash ? -f.face : f.face;
                fx("vf7", f.x - mvd * 150f, f.y - 120f, 0.8f, 1.2f, 10, mvd < 0, true, f.side);
            }
            if (f.state == Fighter.DASH && f.tick == 1) dust(f.x, f.gy(), 5);
            if (f.state == Fighter.DASH && f.tick < 12) {
                Part q = new Part();
                q.x = f.x - f.face * (f.backDash ? -30f : 30f);
                q.y = f.y - 20f - rnd.nextFloat() * 220f;
                q.vx = -f.face * (f.backDash ? -1f : 1f) * 24f;
                q.vy = 0f;
                q.life = q.max = 9;
                q.size = 4f;
                q.type = 1;
                q.color = f.side == 0 ? 0xFFFFB0C0 : 0xFFB0E8FF;
                parts.add(q);
            }
            if (f.state == Fighter.WALK && f.vsy > 1.02f && (f.anim & 7) == 0 && f.face * (f.x - f.opp.x) >= -1000f) {
                dust(f.x - f.face * 20f, f.gy(), 1);
            }
            if (f.state == Fighter.ATK && f.mv == Fighter.M_D && f.tick < 20 && (f.tick & 1) == 0) {
                Part q = new Part();
                q.x = f.x + (rnd.nextFloat() - 0.5f) * 90f;
                q.y = f.y - rnd.nextFloat() * 120f;
                q.vx = 0;
                q.vy = -3f - rnd.nextFloat() * 4f;
                q.life = q.max = 24;
                q.size = 5f;
                q.type = 3;
                q.color = 0xFFFF4060;
                parts.add(q);
            }
        }
    }

    private void limits() {
        List<Fighter> fs = new ArrayList<Fighter>(foes);
        fs.add(0, p1);
        for (Fighter f : fs) clampF(f);
        for (int i = 0; i < fs.size(); i++) {
            for (int k = i + 1; k < fs.size(); k++) {
                Fighter a = fs.get(i), b = fs.get(k);
                boolean ok = a.state != Fighter.DOWN && b.state != Fighter.DOWN && a.state != Fighter.KO && b.state != Fighter.KO
                        && Math.abs(a.y - a.gy() - (b.y - b.gy())) < 140f && Math.abs(a.gz - b.gz) < 40f;
                float dx = b.x - a.x;
                float min = 70f * Math.max(a.sz, b.sz);
                if (ok && Math.abs(dx) < min) {
                    int dir = dx > 0f ? 1 : dx < 0f ? -1 : (i % 2 == 0 ? 1 : -1);
                    float push = min - Math.abs(dx);
                    if (a == p1) {
                        a.x -= dir * push * 0.35f;
                        b.x += dir * push * 0.65f;
                    } else {
                        a.x -= dir * push / 2f;
                        b.x += dir * push / 2f;
                    }
                    clampF(a);
                    clampF(b);
                }
            }
        }
    }

    private void clampF(Fighter f) {
        float lo = stageL + Fighter.HALF, hi = stageR - Fighter.HALF;
        if (f == p1 && screen == PLAY) {
            if (inFight && wave < WAVES) {
                lo = Math.max(lo, ARENA[wave] - half() + 90f);
                hi = Math.min(hi, ARENA[wave] + half() - 90f);
            } else if (wave < WAVES) {
                hi = Math.min(hi, ARENA[wave] - 50f);
            }
        }
        if (f.x < lo) f.x = lo;
        if (f.x > hi) f.x = hi;
    }

    private void stepFx() {
        for (int i = fxs.size() - 1; i >= 0; i--) {
            if (--fxs.get(i).life <= 0) fxs.remove(i);
        }
    }

    private void fx(String n, float x, float y, float s0, float s1, int life, boolean flip, boolean add, int idx) {
        fxr(n, x, y, s0, s1, life, flip, add, idx, 0f);
    }

    private void fxr(String n, float x, float y, float s0, float s1, int life, boolean flip, boolean add, int idx, float rot) {
        Fx v = new Fx();
        v.rot = flip ? -rot : rot;
        v.n = n;
        v.x = x;
        v.y = y;
        v.s0 = s0;
        v.s1 = s1;
        v.life = v.max = life;
        v.flip = flip;
        v.add = add;
        v.idx = idx;
        fxs.add(v);
    }

    private void vfxAttack(Fighter f, int fi) {
        int d = f.face, idx = f.side;
        boolean fl = d < 0;
        float x = f.x, y = f.y;
        switch (f.mv) {
            case Fighter.M_A1:
                fx("vf6", x + d * 230f, y - 150f, 0.8f, 1.1f, 9, fl, true, idx);
                break;
            case Fighter.M_A2:
                fxr("vf1", x + d * 110f, y - 220f, 0.9f, 1.3f, 10, fl, true, idx, -25f);
                break;
            case Fighter.M_A3:
                fxr("vf2", x + d * 150f, y - 110f, 0.9f, 1.3f, 11, fl, true, idx, 50f);
                break;
            case Fighter.M_B:
                if (fi == 1) fx("vf6", x + d * 230f, y - 160f, 0.9f, 1.2f, 9, fl, true, idx);
                else fxr("vf1", x + d * 130f, y - 150f, 1.0f, 1.4f, 10, fl, true, idx, 15f);
                break;
            case Fighter.M_D:
                if (fi == 1) fx("vf7", x + d * 240f, y - 130f, 0.9f, 1.2f, 9, fl, true, idx);
                else if (fi == 2) fxr("vf2", x + d * 130f, y - 160f, 1.0f, 1.4f, 10, fl, true, idx, -15f);
                else {
                    fx("vf5", x + d * 280f, y - 150f, 1.0f, 1.5f, 12, fl, true, idx);
                    fx("vf8", x + d * 330f, y - 150f, 0.8f, 1.6f, 11, fl, true, idx);
                }
                break;
            case Fighter.M_AIR:
                fxr("vf1", x + d * 130f, y - 130f, 0.9f, 1.3f, 10, fl, true, idx, 35f);
                break;
            default:
                break;
        }
    }

    private void stepParts() {
        for (int i = parts.size() - 1; i >= 0; i--) {
            Part q = parts.get(i);
            q.x += q.vx;
            q.y += q.vy;
            if (q.type == 1) {
                q.vx *= 0.9f;
                q.vy *= 0.9f;
            }
            if (--q.life <= 0) parts.remove(i);
        }
    }

    // ===================== menggambar =====================
    private void txt(Canvas c, String s, float x, float y, float size, int col, Paint.Align al) {
        tp.setTextSize(size);
        tp.setTextAlign(al);
        tp.setStyle(Paint.Style.STROKE);
        tp.setStrokeWidth(size * 0.14f);
        tp.setColor(0xCC000000);
        c.drawText(s, x, y, tp);
        tp.setStyle(Paint.Style.FILL);
        tp.setColor(col);
        c.drawText(s, x, y, tp);
    }

    static final int RED = 0xCC8A2050;

    /** Tombol menu bergambar (koordinat dunia); area sentuh disimpan dalam piksel layar. */
    private void button(Canvas c, int id, String label, float cx, float cy, float w, float h, int col) {
        uiP.setAlpha(255);
        ui.drawBox(c, col == RED ? "m_red1" : "m_slate1", cx - w / 2f, cy - h / 2f, w, h, uiP);
        txt(c, label, cx, cy + h * 0.17f, h * 0.46f, 0xFFFFFFFF, Paint.Align.CENTER);
        addBtn(id, cx - w / 2f, cy - h / 2f, w, h);
    }

    private void iconBtn(Canvas c, int id, String name, float cx, float cy, float size) {
        uiP.setAlpha(255);
        ui.drawBox(c, name, cx - size / 2f, cy - size / 2f, size, size, uiP);
        addBtn(id, cx - size / 2f - 10f, cy - size / 2f - 10f, size + 20f, size + 20f);
    }

    private void addBtn(int id, float x, float y, float w, float h) {
        Btn b = new Btn();
        b.x = x * sc;
        b.y = y * sc;
        b.w = w * sc;
        b.h = h * sc;
        b.id = id;
        nextBtns.add(b);
    }

    private void render(Canvas c) {
        nextBtns.clear();
        c.drawColor(0xFF000000);
        float[] cam = camNow();
        c.save();
        c.scale(sc, sc);
        if (shake > 0) c.translate((rnd.nextFloat() - 0.5f) * shake, (rnd.nextFloat() - 0.5f) * shake);
        drawBg(c, cam[0]);
        c.translate(viewW / 2f, Fighter.GROUND);
        c.scale(cam[1], cam[1]);
        c.translate(-cam[0], -Fighter.GROUND);
        drawGround(c, cam[0]);
        drawFighters(c);
        drawProjs(c);
        drawFx(c);
        drawParts(c);
        c.restore();
        c.save();
        c.scale(sc, sc);
        if (screen == TITLE) drawTitle(c);
        else if (screen == EDIT) drawEdit(c);
        else drawHud(c);
        c.restore();
        if (screen == EDIT || (screen == PLAY && !paused && phase != MATCHEND)) drawControls(c);
        if (flashScr > 0) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(((int) (flashScr * 160f) << 24) | 0xFFFFFF);
            c.drawRect(0, 0, sw, sh, p);
        }
        btns = new ArrayList<>(nextBtns);
    }

    private void drawBg(Canvas c, float camx) {
        p.setStyle(Paint.Style.FILL);
        p.setShader(skyShader);
        c.drawRect(-60f, 0, viewW + 60f, HOR, p);
        p.setShader(null);
        p.setColor(0xFFFFFFFF);
        for (int i = 0; i < 80; i++) {
            float sx = (((stars[i * 3] - camx * 0.02f) % viewW) + viewW) % viewW;
            p.setAlpha(120 + (i * 37) % 120);
            c.drawCircle(sx, stars[i * 3 + 1], stars[i * 3 + 2], p);
        }
        p.setAlpha(255);
        p.setShader(moonShader);
        c.drawRect(0, 0, viewW, HOR, p);
        p.setShader(null);
        final float pw = 3500f;
        for (float[] b : bld) {
            if (b == null) continue;
            boolean front = b[3] > 0.5f;
            float k = front ? 0.35f : 0.15f;
            float off = ((-camx * k) % pw + pw) % pw;
            float top = HOR - b[2] - (front ? 0f : 60f);
            for (int m = -1; m <= 1; m++) {
                float bx = b[0] + off + m * pw;
                if (bx > viewW + 40f || bx + b[1] < -40f) continue;
                p.setColor(front ? 0xFF14081F : 0xFF22103A);
                c.drawRect(bx, top, bx + b[1], HOR, p);
                p.setColor(front ? 0xFFFFC870 : 0xFFB08CFF);
                for (int yy = 0; yy < (int) (b[2] / 36f); yy++) {
                    for (int xx = 0; xx < (int) (b[1] / 30f); xx++) {
                        if (((int) b[0] * 7 + yy * 13 + xx * 29) % 5 == 0) {
                            p.setAlpha(front ? 200 : 110);
                            c.drawRect(bx + 10f + xx * 30f, top + 14f + yy * 36f, bx + 22f + xx * 30f, top + 30f + yy * 36f, p);
                        }
                    }
                }
                p.setAlpha(255);
            }
        }
        p.setStyle(Paint.Style.FILL);
    }

    private void drawGround(Canvas c, float camx) {
        float x0 = camx - viewW, x1 = camx + viewW;
        p.setStyle(Paint.Style.FILL);
        p.setShader(groundShader);
        c.drawRect(x0, HOR, x1, VH + 250f, p);
        p.setShader(null);
        p.setColor(0x66FF70A0);
        c.drawRect(x0, HOR, x1, HOR + 4f, p);
        p.setColor(0x22FFFFFF);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f);
        int i0 = (int) Math.floor((camx - viewW) / 110f), i1 = (int) Math.ceil((camx + viewW) / 110f);
        for (int i = i0; i <= i1; i++) {
            float bx = i * 110f;
            path.reset();
            path.moveTo(bx, HOR + 4f);
            path.lineTo(camx + (bx - camx) * 3.2f, VH + 250f);
            c.drawPath(path, p);
        }
        for (int k = 1; k < 5; k++) {
            float yy = HOR + (VH + 250f - HOR) * (k * k) / 25f;
            c.drawLine(x0, yy, x1, yy, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    private void spriteAt(Canvas c, String name, float x, float y, float sx, float sy, float rot, boolean pivot, boolean flip, Paint pp) {
        c.save();
        c.translate(x, y);
        if (pivot) {
            c.translate(0f, -110f);
            c.rotate(rot);
            c.translate(0f, 110f);
        } else {
            c.rotate(rot);
        }
        c.scale(sx, sy);
        atlas.draw(c, name, 0f, 0f, Fighter.SW, flip, pp);
        c.restore();
    }

    private void drawFighters(Canvas c) {
        List<Fighter> fs = new ArrayList<Fighter>(foes);
        fs.add(p1);
        // yang lebih jauh (gz kecil) digambar lebih dulu
        for (int i = 1; i < fs.size(); i++) {
            Fighter f = fs.get(i);
            int k = i - 1;
            while (k >= 0 && fs.get(k).gz > f.gz) {
                fs.set(k + 1, fs.get(k));
                k--;
            }
            fs.set(k + 1, f);
        }
        for (Fighter f : fs) drawFighter(c, f);
    }

    private void drawFighter(Canvas c, Fighter f) {
        int idx = f.side;
        float ds = (1f + f.gz / 900f) * f.sz;
        float gy = f.gy();
        // bayangan
        float hgt = Math.max(0f, gy - f.y);
        float sw2 = Math.max(30f, 85f - hgt * 0.15f) * ds;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x66000000);
        c.drawOval(f.x - sw2, gy - 8f * ds, f.x + sw2, gy + 12f * ds, p);
        boolean ultAura = f.state == Fighter.ATK && f.mv == Fighter.M_D && f.tick < 34;
        if (ultAura) {
            c.save();
            c.translate(f.x, f.y - 130f * ds);
            c.rotate(f.anim * 9f);
            fxAdd[idx].setAlpha(140);
            atlas.draw(c, "vf9", 0f, 0f, (1.5f + (f.tick % 6) * 0.03f) * ds, false, fxAdd[idx]);
            fxAdd[idx].setAlpha(255);
            c.restore();
        }
        for (int i = 0; i < 8; i++) {
            if (f.tAge[i] >= 14 || f.tFrame[i] == null) continue;
            ghost[idx].setAlpha((int) ((1f - f.tAge[i] / 14f) * 120f));
            spriteAt(c, f.tFrame[i], f.tx[i], f.ty[i], f.tsx[i] * ds, f.tsy[i] * ds, f.trot[i], false, f.tface[i] < 0, ghost[idx]);
        }
        boolean blink = f.inv > 0 && f.state != Fighter.ATK && (f.anim & 2) == 0 && f.state != Fighter.DASH && f.state != Fighter.KO;
        if (!blink) {
            int fade = f.state == Fighter.KO && f.tick > 70 ? Math.max(0, 255 - (f.tick - 70) * 6) : 255;
            if (f.prevFrame != null && f.frameT < 4 && f.state != Fighter.KO) {
                prevP[idx].setAlpha((int) ((1f - f.frameT / 4f) * 170f));
                spriteAt(c, f.prevFrame, f.x + f.jit, f.y + f.voy * ds, f.vsx * ds, f.vsy * ds, f.vrot, false, f.face < 0, prevP[idx]);
            }
            Paint pp = spr[idx * 2 + (f.flash > 0 ? 1 : 0)];
            pp.setAlpha(fade);
            spriteAt(c, f.frame(), f.x + f.jit, f.y + f.voy * ds, f.vsx * ds, f.vsy * ds, f.vrot, false, f.face < 0, pp);
            pp.setAlpha(255);
        }
        if (f.guarding || f.state == Fighter.BLOCK) {
            addP.setStyle(Paint.Style.STROKE);
            addP.setStrokeWidth(10f);
            addP.setColor(f.state == Fighter.BLOCK ? 0xFF60A0FF : 0xFF203860);
            float sx = f.x + f.face * 46f * ds;
            c.drawArc(sx - 70f * ds, f.y - 270f * ds, sx + 70f * ds, f.y - 10f * ds, f.face > 0 ? -70f : 110f, 140f, false, addP);
            addP.setStyle(Paint.Style.FILL);
        }
        // bar nyawa di atas kepala musuh
        if (f != p1 && !f.boss && f.hp > 0f && f.hp < f.maxhp && f.state != Fighter.KO) {
            float bw = 110f, bx = f.x - bw / 2f, by = gy - 340f * ds;
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xCC000000);
            c.drawRect(bx - 3f, by - 3f, bx + bw + 3f, by + 13f, p);
            p.setColor(0xFFFF4458);
            c.drawRect(bx, by, bx + bw * Math.max(0f, f.hp / f.maxhp), by + 10f, p);
        }
    }

    private void drawProjs(Canvas c) {
        for (Proj j : projs) {
            boolean fl = j.vx < 0;
            float d = fl ? -1f : 1f;
            int o = j.owner.side;
            float y = Fighter.GROUND + j.gz + j.yh;
            float ds = 1f + j.gz / 900f;
            fxAdd[o].setAlpha(150);
            atlas.draw(c, "vf7", j.x - d * 150f * ds, y, 0.9f * ds, fl, fxAdd[o]);
            fxAdd[o].setAlpha(255);
            atlas.draw(c, "vf5", j.x, y, 0.75f * ds, fl, fxAdd[o]);
        }
    }

    private void drawFx(Canvas c) {
        for (Fx v : fxs) {
            float a = v.life / (float) v.max;
            Paint pp = v.add ? fxAdd[v.idx] : fxNorm[v.idx];
            pp.setAlpha((int) (255f * Math.min(1f, a * 1.8f)));
            c.save();
            c.translate(v.x, v.y);
            if (v.rot != 0f) c.rotate(v.rot);
            atlas.draw(c, v.n, 0f, 0f, v.s0 + (v.s1 - v.s0) * (1f - a), v.flip, pp);
            c.restore();
            pp.setAlpha(255);
        }
    }

    private void drawParts(Canvas c) {
        for (Part q : parts) {
            float a = q.life / (float) q.max;
            if (q.type == 1) {
                addP.setStyle(Paint.Style.STROKE);
                addP.setStrokeWidth(q.size * a + 1f);
                addP.setColor(q.color);
                c.drawLine(q.x, q.y, q.x - q.vx * 2.2f, q.y - q.vy * 2.2f, addP);
            } else if (q.type == 2) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(6f * a + 1f);
                p.setColor(q.color);
                p.setAlpha((int) (a * 255));
                c.drawCircle(q.x, q.y, q.size * (2.2f - a * 1.2f) * 1.5f, p);
                p.setAlpha(255);
            } else if (q.type == 4) {
                addP.setStyle(Paint.Style.STROKE);
                addP.setStrokeWidth(12f * a + 2f);
                addP.setColor(0xFFFFFFFF);
                float len = q.size * (1.3f - a * 0.3f) / 2f;
                c.drawLine(q.x - q.vx * len, q.y - q.vy * len, q.x + q.vx * len, q.y + q.vy * len, addP);
            } else if (q.type == 3) {
                addP.setStyle(Paint.Style.FILL);
                addP.setColor(q.color);
                c.drawCircle(q.x, q.y, q.size * a + 1f, addP);
            } else {
                p.setStyle(Paint.Style.FILL);
                p.setColor(q.color);
                p.setAlpha((int) (a * 90));
                c.drawCircle(q.x, q.y, q.size * (1.4f - a * 0.4f), p);
                p.setAlpha(255);
            }
        }
        addP.setStyle(Paint.Style.FILL);
        p.setStyle(Paint.Style.FILL);
    }

    private void hudSide(Canvas c, Fighter f, int idx, float hs, float y) {
        float hp = Math.max(0f, f.hp) / f.maxhp, lag = Math.max(0f, idx == 0 ? lag1 : lag2) / f.maxhp;
        Paint pp = spr[idx * 2];
        c.save();
        if (idx == 0) {
            c.translate(14f, y);
        } else {
            c.translate(viewW - 14f, y);
            c.scale(-1f, 1f);
        }
        c.scale(hs, hs);
        // potret di lubang cincin
        boolean hurt = f.flash > 0 || f.hp < 250f;
        c.save();
        path.reset();
        path.addCircle(163f, 68.5f, 45f, Path.Direction.CW);
        c.clipPath(path);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF10141C);
        c.drawRect(110f, 15f, 220f, 125f, p);
        atlas.drawBox(c, hurt ? "face1" : "face0", 163f - 50f, 68.5f - 52f, 100f, 100f, pp);
        c.restore();
        ui.drawBox(c, "hud_hp", 0f, 0f, ui.w("hud_hp"), ui.h("hud_hp"), pp);
        // isi bar nyawa (slot sudah digelapkan di aset)
        slot.reset();
        slot.moveTo(236f, 46.5f);
        slot.lineTo(593f, 46.5f);
        slot.lineTo(577f, 69.5f);
        slot.lineTo(221f, 69.5f);
        slot.close();
        c.save();
        c.clipPath(slot);
        p.setStyle(Paint.Style.FILL);
        if (lag > hp) {
            c.save();
            c.clipRect(221f, 40f, 221f + 372f * lag, 75f);
            p.setColor(0xFFFFD870);
            c.drawRect(221f, 40f, 600f, 75f, p);
            c.restore();
        }
        c.clipRect(221f, 40f, 221f + 372f * hp, 75f);
        boolean low = f.hp < 250f;
        p.setColor(low ? 0xFFFF6070 : 0xFF50F0B0);
        c.drawRect(221f, 40f, 600f, 58f, p);
        p.setColor(low ? 0xFFD02840 : 0xFF20B880);
        c.drawRect(221f, 58f, 600f, 75f, p);
        c.restore();
        // bar energi
        c.save();
        c.translate(318f, 78f);
        c.scale(0.85f, 0.85f);
        ui.drawBox(c, "hud_en", 0f, 0f, ui.w("hud_en"), ui.h("hud_en"), pp);
        float mf = Math.max(0f, Math.min(1f, f.meter / 100f));
        slot.reset();
        slot.moveTo(53f, 13.5f);
        slot.lineTo(273f, 13.5f);
        slot.lineTo(256f, 33.5f);
        slot.lineTo(38f, 33.5f);
        slot.close();
        c.clipPath(slot);
        c.clipRect(38f, 10f, 38f + 235f * mf, 36f);
        boolean full = f.meter >= 100f;
        int pulse = full ? (int) (40f * Math.sin(f.anim * 0.3f) + 40f) : 0;
        p.setColor(full ? 0xFFFFC840 : 0xFF38D8FF);
        c.drawRect(0f, 0f, 300f, 24f, p);
        p.setColor(full ? (0xFFFFE890 - (pulse << 8)) : 0xFF1890D0);
        c.drawRect(0f, 24f, 300f, 40f, p);
        c.restore();
        c.restore();
        txt(c, idx == 0 ? "ROSE" : f.boss ? "BOSS" : "SHADE", idx == 0 ? 14f + 232f * hs : viewW - 14f - 232f * hs, y + 139f * hs + 24f, 24f, 0xFFFFFFFF,
                idx == 0 ? Paint.Align.LEFT : Paint.Align.RIGHT);
    }

    private void drawHud(Canvas c) {
        float mid = viewW / 2f;
        float hs = Math.min(0.85f, (mid - 100f) / 620f);
        hudSide(c, p1, 0, hs, 10f);
        if (tgt != null && (tgt.hp > 0f || tgt.state != Fighter.KO)) hudSide(c, tgt, 1, hs, 10f);
        // gelombang
        uiP.setAlpha(255);
        ui.drawBox(c, "hud_timer", mid - 68f, 6f, 136f, 135f, uiP);
        txt(c, "WAVE", mid, 64f, 20f, 0xFFFFC0C8, Paint.Align.CENTER);
        txt(c, Math.min(WAVES, wave + (inFight ? 1 : 1)) + "/" + WAVES, mid, 108f, 40f, 0xFFFFFFFF, Paint.Align.CENTER);
        if (phase != MATCHEND && !paused) iconBtn(c, 20, "i_pause", mid, 214f, 62f);
        if (phase == FIGHT) {
            String tip = inFight ? "Kalahkan semua musuh (" + alive() + ")" : (wave < WAVES ? "Maju ke kanan" : "");
            txt(c, tip, mid, 262f, 26f, 0xFFFFE9A8, Paint.Align.CENTER);
        }
        // kombo
        if (p1.combo >= 2) {
            float pop = 1f + Math.min(0.3f, p1.comboT > 90 ? (p1.comboT - 90) * 0.03f : 0f);
            txt(c, String.valueOf(p1.combo), 120f, 330f, 100f * pop, 0xFF7CFF6C, Paint.Align.CENTER);
            txt(c, "HIT!", 120f, 380f, 46f * pop, 0xFFFFFFFF, Paint.Align.CENTER);
        }
        // panah maju
        if (phase == FIGHT && !inFight && wave < WAVES && (goT / 20) % 2 == 0) {
            txt(c, "GO >>", viewW - 150f, 470f, 70f, 0xFFFFE060, Paint.Align.CENTER);
        }
        // pengumuman
        if (phase == INTRO) {
            if (pt < 55) txt(c, "STAGE 1", mid, 420f, 120f, 0xFFFFFFFF, Paint.Align.CENTER);
            else txt(c, "FIGHT!", mid, 420f, 140f, 0xFFFF5060, Paint.Align.CENTER);
        } else if (phase == KOWAIT) {
            txt(c, roundWinner == 0 ? "CLEAR!" : "K.O.", mid, 420f, 170f, roundWinner == 0 ? 0xFFFFD060 : 0xFFFF5060, Paint.Align.CENTER);
        } else if (bannerT > 0 && !banner.isEmpty()) {
            txt(c, banner, mid, 400f, bossWave && inFight ? 150f : 120f, bossWave && inFight ? 0xFFFF5060 : 0xFFFFFFFF, Paint.Align.CENTER);
        }
        if (ultBanner > 0) {
            float a = Math.min(1f, ultBanner / 20f);
            tp.setAlpha((int) (a * 255));
            txt(c, "ULTIMATE", mid, 330f, 110f, 0xFFFF80C0, Paint.Align.CENTER);
            tp.setAlpha(255);
        }
        if (phase == MATCHEND) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xAA000000);
            c.drawRect(0, 0, viewW, VH, p);
            uiP.setAlpha(255);
            ui.drawBox(c, "panel", mid - 380f, 200f, 760f, 540f, uiP);
            boolean win = roundWinner == 0;
            txt(c, win ? "MISI SELESAI" : "GAGAL", mid, 360f, 120f, win ? 0xFFFFD060 : 0xFFFF5060, Paint.Align.CENTER);
            button(c, 22, win ? "MAIN LAGI" : "COBA LAGI", mid, 510f, 400f, 92f, RED);
            button(c, 23, "MENU", mid, 630f, 400f, 92f, 0);
        } else if (paused) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xBB000000);
            c.drawRect(0, 0, viewW, VH, p);
            uiP.setAlpha(255);
            ui.drawBox(c, "panel", mid - 330f, 130f, 660f, 680f, uiP);
            txt(c, "PAUSE", mid, 245f, 96f, 0xFFFFFFFF, Paint.Align.CENTER);
            button(c, 21, "RESUME", mid, 340f, 400f, 88f, RED);
            button(c, 22, "ULANGI MISI", mid, 445f, 400f, 88f, 0);
            button(c, 24, "ATUR TOMBOL", mid, 550f, 400f, 88f, 0);
            button(c, 23, "MENU", mid, 655f, 400f, 88f, 0);
        }
    }

    private void drawTitle(Canvas c) {
        float mid = viewW / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x55000000);
        c.drawRect(0, 0, viewW, VH, p);
        txt(c, "LUNAR CLASH", mid, 190f, 150f, 0xFFFFFFFF, Paint.Align.CENTER);
        txt(c, "ROSE  -  Misi Wave", mid, 260f, 44f, 0xFFFF90B0, Paint.Align.CENTER);
        button(c, 1, "MULAI MISI", mid, 410f, 420f, 100f, RED);
        String[] dn = {"EASY", "NORMAL", "HARD"};
        button(c, 2, "AI: " + dn[diff], mid, 520f, 420f, 84f, 0);
        button(c, 3, soundOn ? "SOUND: ON" : "SOUND: OFF", mid, 615f, 420f, 84f, 0);
        button(c, 4, "ATUR TOMBOL", mid, 710f, 420f, 84f, 0);
        txt(c, "Serang x3 = kombo   Skill 1/2 punya cooldown   Ultimate: energi penuh", mid, 830f, 30f, 0xFFFFFFFF, Paint.Align.CENTER);
    }

    private void drawEdit(Canvas c) {
        float mid = viewW / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x88000000);
        c.drawRect(0, 0, viewW, VH, p);
        txt(c, "ATUR TOMBOL", mid, 62f, 46f, 0xFFFFFFFF, Paint.Align.CENTER);
        button(c, 30, "UKURAN -", mid - 270f, 120f, 250f, 64f, 0);
        button(c, 31, "UKURAN +", mid, 120f, 250f, 64f, 0);
        button(c, 34, "RESET", mid + 270f, 120f, 250f, 64f, 0);
        button(c, 32, "OPASITAS -", mid - 270f, 200f, 250f, 64f, 0);
        button(c, 33, "OPASITAS +", mid, 200f, 250f, 64f, 0);
        button(c, 35, "SELESAI", mid + 270f, 200f, 250f, 64f, RED);
        int k = sel;
        txt(c, CNAME[k] + "   ukuran " + Math.round(ls[k] * 100f) + "%   opasitas " + Math.round(lop * 100f) + "%", mid, 272f, 28f, 0xFFFFE060, Paint.Align.CENTER);
        txt(c, "Seret tombol untuk memindah, ketuk untuk memilih", mid, 312f, 24f, 0xFFFFFFFF, Paint.Align.CENTER);
    }

    private void drawControls(Canvas c) {
        float[] k = ctl();
        boolean ed = screen == EDIT;
        int h = held;
        String[] nm = {"", "b_a", "j_knob", "b_sub", "b_sub", "b_ult", "b_dash", "b_guard"};
        String[] lt = {"", "", "", "1", "2", "", "", ""};
        for (int i = 0; i < CN; i++) {
            float x = k[i * 3], y = k[i * 3 + 1], r = k[i * 3 + 2];
            boolean on = !ed && (h & (i == 0 ? (Fighter.BL | Fighter.BR | Fighter.BU | Fighter.BDN) : CBIT[i])) != 0;
            int al = (int) (255f * Math.max(ed ? 0.4f : 0f, on ? 1f : lop));
            uiP.setAlpha(al);
            if (i == 0) {
                ui.drawBox(c, "j_ring", x - r, y - r, 2f * r, 2f * r, uiP);
                float kx = ed ? 0f : joyX * r * 0.45f, ky = ed ? 0f : joyY * r * 0.45f;
                float kr = r * 0.5f;
                uiP.setAlpha(on ? 255 : al);
                ui.drawBox(c, "j_knob", x + kx - kr, y + ky - kr, 2f * kr, 2f * kr, uiP);
            } else {
                float rr = on ? r * 0.92f : r;
                ui.drawBox(c, nm[i], x - rr, y - rr, 2f * rr, 2f * rr, uiP);
                if (i == 5 && !ed) {
                    boolean ready = p1.meter >= 100f;
                    if (!ready) {
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(((int) (al * 0.5f) << 24));
                        c.drawCircle(x, y, rr * 0.96f, p);
                    }
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(r * 0.09f);
                    p.setColor(ready ? 0xFFFFC840 : 0xFF38D8FF);
                    p.setAlpha(ready ? 160 + (int) (95f * Math.sin(p1.anim * 0.3f)) : al);
                    c.drawArc(x - r * 1.06f, y - r * 1.06f, x + r * 1.06f, y + r * 1.06f, -90f, ready ? 360f : p1.meter * 3.6f, false, p);
                    p.setAlpha(255);
                    p.setStyle(Paint.Style.FILL);
                }
                if (i == 2) {
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(0xEEFFFFFF);
                    path.reset();
                    path.moveTo(x, y - rr * 0.45f);
                    path.lineTo(x - rr * 0.38f, y + rr * 0.05f);
                    path.lineTo(x - rr * 0.14f, y + rr * 0.05f);
                    path.lineTo(x - rr * 0.14f, y + rr * 0.42f);
                    path.lineTo(x + rr * 0.14f, y + rr * 0.42f);
                    path.lineTo(x + rr * 0.14f, y + rr * 0.05f);
                    path.lineTo(x + rr * 0.38f, y + rr * 0.05f);
                    path.close();
                    c.drawPath(path, p);
                }
                if ((i == 3 || i == 4) && !ed) {
                    int cd = i == 3 ? p1.cdB : p1.cdC;
                    int cdMax = i == 3 ? Fighter.CD_B : Fighter.CD_C;
                    if (cd > 0) {
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(0xAA000000);
                        c.drawCircle(x, y, rr * 0.96f, p);
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(r * 0.09f);
                        p.setColor(0xFF38D8FF);
                        c.drawArc(x - r * 1.06f, y - r * 1.06f, x + r * 1.06f, y + r * 1.06f, -90f, 360f * (1f - cd / (float) cdMax), false, p);
                        p.setStyle(Paint.Style.FILL);
                        txt(c, String.valueOf((cd + 59) / 60), x, y + r * 0.3f, r * 0.9f, 0xFFFFFFFF, Paint.Align.CENTER);
                    }
                }
                if (!lt[i].isEmpty()) {
                    tp.setAlpha(al);
                    txt(c, lt[i], x + r * 0.62f, y - r * 0.5f, r * 0.55f, 0xFFFFFFFF, Paint.Align.CENTER);
                    tp.setAlpha(255);
                }
            }
            if (ed) {
                p.setStyle(Paint.Style.STROKE);
                boolean sl = i == sel;
                p.setStrokeWidth(sl ? 7f : 3f);
                p.setColor(sl ? 0xFFFFE060 : 0x88FFFFFF);
                c.drawCircle(x, y, r * 1.08f, p);
                p.setStyle(Paint.Style.FILL);
                txt(c, CNAME[i], x, y + r * 1.08f + 28f, 26f, sl ? 0xFFFFE060 : 0xFFFFFFFF, Paint.Align.CENTER);
            }
        }
        uiP.setAlpha(255);
    }
}
