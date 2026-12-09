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
    static final int TITLE = 0, PLAY = 1;
    static final int INTRO = 0, FIGHT = 1, KOWAIT = 2, MATCHEND = 3;
    static final float HUE = 190f;
    static final float STAGE_C = 1000f;

    private final Atlas atlas = new Atlas();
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

    private final Fighter p1 = new Fighter(0), p2 = new Fighter(1);
    private final float[] hb = new float[4], hu = new float[4];

    static final class Btn {
        float x, y, w, h;
        int id;
    }

    static final class Proj {
        float x, y, vx;
        int owner, life;
    }

    static final class Fx {
        String n;
        float x, y, s0, s1;
        int life, max, idx;
        boolean flip, add;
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
        PROJ_MV.fr = new String[]{"cb1"};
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
    private final Paint[] spr = new Paint[4]; // p1, p1 kilat, p2, p2 kilat
    private final Paint[] ghost = new Paint[2], prevP = new Paint[2];
    private float camX = STAGE_C, camZ = 1.2f, camKick;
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
        p1.opp = p2;
        p2.opp = p1;
        atlas.load(c);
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
        stageL = STAGE_C - 800f;
        stageR = STAGE_C + 800f;
        makeShaders();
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
        skyShader = new LinearGradient(0, 0, 0, Fighter.GROUND, new int[]{0xFF0A0620, 0xFF2A1250, 0xFF6A2260}, null, Shader.TileMode.CLAMP);
        moonShader = new RadialGradient(viewW * 0.72f, 190f, 200f, new int[]{0xFFFFF4D6, 0x88FFB6A0, 0x00FFB6A0},
                new float[]{0.3f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        groundShader = new LinearGradient(0, Fighter.GROUND, 0, VH + 250f, 0xFF3A1238, 0xFF0A0414, Shader.TileMode.CLAMP);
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
    /** Posisi tombol: [x, y, radius] x 9, urutan sama dengan bit: kiri kanan lompat A B C D dash guard. */
    private float[] ctl() {
        float u = sh * 0.15f;
        float[] c = ctlBuf;
        set(c, 0, 1.0f * u, sh - 0.95f * u, 0.6f * u);       // kiri
        set(c, 1, 2.75f * u, sh - 0.95f * u, 0.6f * u);      // kanan
        set(c, 2, 1.875f * u, sh - 2.5f * u, 0.6f * u);     // lompat
        set(c, 3, sw - 1.3f * u, sh - 0.95f * u, 0.62f * u); // A
        set(c, 4, sw - 3.0f * u, sh - 1.0f * u, 0.62f * u);  // B
        set(c, 5, sw - 1.3f * u, sh - 2.65f * u, 0.62f * u); // C
        set(c, 6, sw - 3.0f * u, sh - 2.75f * u, 0.62f * u); // D
        set(c, 7, sw - 4.75f * u, sh - 0.9f * u, 0.55f * u); // dash
        set(c, 8, sw - 4.75f * u, sh - 2.5f * u, 0.55f * u); // guard
        return c;
    }

    private static void set(float[] c, int k, float x, float y, float r) {
        c[k * 3] = x;
        c[k * 3 + 1] = y;
        c[k * 3 + 2] = r;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int act = e.getActionMasked();
        int ai = e.getActionIndex();
        if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_POINTER_DOWN) {
            taps.add(new float[]{e.getX(ai), e.getY(ai)});
        }
        float[] c = ctl();
        int mask = 0;
        if (act != MotionEvent.ACTION_UP && act != MotionEvent.ACTION_CANCEL) {
            for (int i = 0; i < e.getPointerCount(); i++) {
                if (act == MotionEvent.ACTION_POINTER_UP && i == ai) continue;
                float x = e.getX(i), y = e.getY(i);
                int best = -1;
                float bd = 1e9f;
                for (int k = 0; k < Fighter.NB; k++) {
                    float dx = x - c[k * 3], dy = y - c[k * 3 + 1];
                    float d = (float) Math.sqrt(dx * dx + dy * dy);
                    if (d < c[k * 3 + 2] * 1.35f && d < bd) {
                        bd = d;
                        best = k;
                    }
                }
                if (best >= 0) mask |= 1 << best;
            }
        }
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

    // ===== alur pertandingan =====
    private float cx() {
        return STAGE_C;
    }

    private void toTitle() {
        screen = TITLE;
        paused = false;
        projs.clear();
        parts.clear();
        fxs.clear();
        p1.reset(cx() - 330f, 1);
        p2.reset(cx() + 330f, -1);
        p1.wins = p2.wins = 0;
        held = 0;
        updateCam(true);
    }

    private void startMatch() {
        screen = PLAY;
        paused = false;
        round = 1;
        p1.wins = 0;
        p2.wins = 0;
        p1.meter = p2.meter = 0;
        startRound();
    }

    private void startRound() {
        float m1 = p1.meter, m2 = p2.meter;
        p1.reset(cx() - 260f, 1);
        p2.reset(cx() + 260f, -1);
        p1.meter = m1 * 0.5f;
        p2.meter = m2 * 0.5f;
        projs.clear();
        parts.clear();
        fxs.clear();
        timer = 99 * 60;
        phase = INTRO;
        pt = 0;
        hitstop = 0;
        shake = 0;
        lag1 = lag2 = Fighter.MAXHP;
        roundWinner = -1;
        ultBanner = 0;
        held = 0;
        camKick = 0f;
        updateCam(true);
    }

    private void updateCam(boolean snap) {
        float dist = Math.abs(p1.x - p2.x);
        float tz = Math.max(0.9f, Math.min(1.3f, viewW / (dist + 600f)));
        float tx = (p1.x + p2.x) / 2f;
        if (snap) {
            camZ = tz;
            camX = tx;
        } else {
            camZ += (tz - camZ) * 0.08f;
            camX += (tx - camX) * 0.14f;
        }
        camKick *= 0.88f;
    }

    private float[] camNow() {
        float z = camZ * (1f + camKick);
        float half = viewW / (2f * z);
        float lo = stageL - 120f + half, hi = stageR + 120f - half;
        float x = lo > hi ? STAGE_C : Math.max(lo, Math.min(hi, camX));
        return new float[]{x, z};
    }

    private void step() {
        processTaps();
        if (shake > 0) shake = Math.max(0, shake - 0.8f);
        if (flashScr > 0) flashScr = Math.max(0, flashScr - 0.06f);
        if (ultBanner > 0) ultBanner--;
        if (screen == TITLE) {
            p1.input(0);
            p2.input(0);
            p1.tick();
            p2.tick();
            updateCam(false);
            return;
        }
        if (paused) return;
        pt++;
        updateCam(false);
        stepFx();
        stepParts();
        switch (phase) {
            case INTRO:
                p1.input(0);
                p2.input(0);
                p1.tick();
                p2.tick();
                if (pt >= 110) {
                    phase = FIGHT;
                    pt = 0;
                }
                break;
            case FIGHT:
                fightStep(held, p2.ai(diff));
                break;
            case KOWAIT:
                if (pt < 80 && (pt & 1) == 1) break; // gerak lambat
                p1.input(0);
                p2.input(0);
                p1.threat = p2.threat = false;
                p1.tick();
                p2.tick();
                stepProjs(false);
                limits();
                drain();
                if (pt >= 70) {
                    if (roundWinner == 0 && (p1.free() || p1.state == Fighter.JUMP && p1.ground())) p1.state = Fighter.WIN;
                    if (roundWinner == 1 && (p2.free() || p2.state == Fighter.JUMP && p2.ground())) p2.state = Fighter.WIN;
                }
                if (pt >= 190) endRound();
                break;
            default:
                p1.input(0);
                p2.input(0);
                p1.tick();
                p2.tick();
                break;
        }
        lag1 += (Math.max(p1.hp, 0) - lag1) * (lag1 > p1.hp ? 0.03f : 1f);
        lag2 += (Math.max(p2.hp, 0) - lag2) * (lag2 > p2.hp ? 0.03f : 1f);
    }

    private void fightStep(int in1, int in2) {
        p1.input(in1);
        p2.input(in2);
        if (hitstop > 0) {
            hitstop--;
            return;
        }
        p1.canProj = p2.canProj = true;
        for (Proj j : projs) {
            if (j.owner == 0) p1.canProj = false;
            else p2.canProj = false;
        }
        p1.threat = threat(p1, 0);
        p2.threat = threat(p2, 1);
        p1.tick();
        p2.tick();
        spawnProjs(p1, 0);
        spawnProjs(p2, 1);
        // uji dulu keduanya, baru terapkan (bisa saling kena)
        boolean h1 = test(p1, p2), h2 = test(p2, p1);
        if (h1) apply(p1, p2);
        if (h2) apply(p2, p1);
        stepProjs(true);
        limits();
        drain();
        if (p1.combo > 0 && (p2.state == Fighter.IDLE || p2.state == Fighter.WALK || p2.state == Fighter.JUMP
                || p2.state == Fighter.ATK || p2.state == Fighter.DASH || p2.state == Fighter.BLOCK)) p1.combo = 0;
        if (p2.combo > 0 && (p1.state == Fighter.IDLE || p1.state == Fighter.WALK || p1.state == Fighter.JUMP
                || p1.state == Fighter.ATK || p1.state == Fighter.DASH || p1.state == Fighter.BLOCK)) p2.combo = 0;
        if (p1.hp <= 0 || p2.hp <= 0) {
            enterKO(p1.hp <= 0 && p2.hp <= 0 ? 2 : (p1.hp <= 0 ? 1 : 0));
            return;
        }
        if (--timer <= 0) {
            enterKO(p1.hp > p2.hp ? 0 : p2.hp > p1.hp ? 1 : 2);
            resultKind = 1;
        }
    }

    private boolean threat(Fighter f, int idx) {
        Fighter o = f.opp;
        if (o.state == Fighter.ATK && Math.abs(o.x - f.x) < 420f && o.mv != Fighter.M_C) return true;
        for (Proj j : projs) {
            if (j.owner != idx && Math.abs(j.x - f.x) < 450f && (j.x - f.x) * j.vx < 0) return true;
        }
        return false;
    }

    private void enterKO(int winner) {
        phase = KOWAIT;
        pt = 0;
        roundWinner = winner;
        resultKind = 0;
        if (winner == 0 || winner == 2) p1.wins++;
        if (winner == 1 || winner == 2) p2.wins++;
        if (winner != 2 && timer > 0) {
            shake = 14f;
            flashScr = 0.6f;
        }
    }

    private void endRound() {
        if (p1.wins >= 2 || p2.wins >= 2) {
            phase = MATCHEND;
            pt = 0;
            return;
        }
        round++;
        resultKind = 0;
        startRound();
    }

    private void spawnProjs(Fighter f, int idx) {
        if (!f.spawnProj) return;
        f.spawnProj = false;
        Proj j = new Proj();
        j.owner = idx;
        j.x = f.x + f.face * 90f;
        j.y = f.y - 170f;
        j.vx = f.face * 13f;
        j.life = 90;
        projs.add(j);
        fx("vs6", j.x - f.face * 20f, j.y, 1.4f, 2.2f, 9, f.face < 0, true, idx);
    }

    private void stepProjs(boolean live) {
        for (int i = projs.size() - 1; i >= 0; i--) {
            Proj j = projs.get(i);
            j.x += j.vx;
            j.life--;
            boolean dead = j.life <= 0 || j.x < stageL - 200f || j.x > stageR + 200f;
            if (live && !dead) {
                Fighter a = j.owner == 0 ? p1 : p2, b = a.opp;
                b.hurtBox(hu);
                if (j.x > hu[0] - 30f && j.x < hu[2] + 30f && j.y > hu[1] - 40f && j.y < hu[3] + 20f && b.hittable()) {
                    boolean blocked = b.canBlock();
                    b.takeHit(a, PROJ_MV, 0, blocked);
                    contact(b.x - a.face * 20f, j.y, blocked, 0.7f);
                    hitstop = Math.max(hitstop, blocked ? 4 : 6);
                    dead = true;
                }
            }
            if (dead) projs.remove(i);
        }
    }

    private boolean test(Fighter a, Fighter b) {
        if (!a.attackActive() || !b.hittable()) return false;
        a.hitBox(hb);
        b.hurtBox(hu);
        return hb[0] < hu[2] && hb[2] > hu[0] && hb[1] < hu[3] && hb[3] > hu[1];
    }

    private void apply(Fighter a, Fighter b) {
        Fighter.Mv m = Fighter.MV[a.mv];
        int f = a.frameIdx();
        boolean blocked = b.canBlock();
        float d = b.takeHit(a, m, f, blocked);
        a.hitMask |= 1 << f;
        hitstop = Math.max(hitstop, m.hitstop - (blocked ? 2 : 0));
        float cxp = (Math.max(hb[0], hu[0]) + Math.min(hb[2], hu[2])) / 2f;
        float cyp = (Math.max(hb[1], hu[1]) + Math.min(hb[3], hu[3])) / 2f;
        contact(cxp, cyp, blocked, d > 80f ? 1.5f : 1f);
        if (!blocked) {
            shake = Math.max(shake, Math.min(16f, 4f + d * 0.12f));
            camKick = Math.min(0.08f, camKick + 0.03f + d * 0.0004f);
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
            fx("vi2", x, y, 1.0f, 2.2f, 10, false, true, 1);
        } else {
            fx("vi1", x, y, 1.3f * big, 2.4f * big, 9, false, true, 0);
            fx("vi2", x, y, 1.0f * big, 2.8f * big, 12, false, true, 0);
            fx("vi3", x, y, 1.2f * big, 2.2f * big, 14, false, true, 0);
            if (big > 1.2f) fx("vi5", x, y, 1.4f, 3.2f, 11, false, true, 0);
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
        Fighter[] fs = {p1, p2};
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
                dust(f.x, Fighter.GROUND, 6);
                fx("vi7", f.x, Fighter.GROUND - 40f, 1.4f, 2.4f, 14, false, false, f.side);
            }
            if (f.state == Fighter.ATK && f.mv == Fighter.M_D && f.tick == 2) {
                fx("vs5", f.x, f.y - 130f, 2.4f, 3.4f, 40, false, true, f.side);
            }
            if (f.state == Fighter.DASH && f.tick == 1) {
                int mvd = f.backDash ? -f.face : f.face;
                fx("vi0", f.x - mvd * 90f, f.y - 110f, 2.2f, 3.0f, 10, mvd < 0, true, f.side);
            }
            if (f.state == Fighter.DASH && f.tick == 1) dust(f.x, Fighter.GROUND, 5);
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
                dust(f.x - f.face * 20f, Fighter.GROUND, 1);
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
        Fighter[] fs = {p1, p2};
        for (Fighter f : fs) clampF(f);
        float dx = p2.x - p1.x;
        boolean low = Math.abs(p1.y - p2.y) < 140f && p1.state != Fighter.DOWN && p2.state != Fighter.DOWN
                && p1.state != Fighter.KO && p2.state != Fighter.KO;
        if (low && Math.abs(dx) < 70f) {
            int dir = dx > 0f ? 1 : dx < 0f ? -1 : p1.face;
            float push = 70f - Math.abs(dx);
            p1.x -= dir * push / 2f;
            p2.x += dir * push / 2f;
            clampF(p1);
            clampF(p2);
            if (Math.abs(p2.x - p1.x) < 70f) {
                boolean w1 = p1.x <= stageL + Fighter.HALF + 0.5f || p1.x >= stageR - Fighter.HALF - 0.5f;
                boolean w2 = p2.x <= stageL + Fighter.HALF + 0.5f || p2.x >= stageR - Fighter.HALF - 0.5f;
                if (w2 && !w1) p1.x = p2.x - dir * 70f;
                else p2.x = p1.x + dir * 70f;
                clampF(p1);
                clampF(p2);
            }
        }
    }

    private void clampF(Fighter f) {
        float lo = stageL + Fighter.HALF, hi = stageR - Fighter.HALF;
        if (f.x < lo) f.x = lo;
        if (f.x > hi) f.x = hi;
    }

    private void stepFx() {
        for (int i = fxs.size() - 1; i >= 0; i--) {
            if (--fxs.get(i).life <= 0) fxs.remove(i);
        }
    }

    private void fx(String n, float x, float y, float s0, float s1, int life, boolean flip, boolean add, int idx) {
        Fx v = new Fx();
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
                fx("vs4", x + d * 150f, y - 140f, 2.0f, 2.7f, 9, fl, true, idx);
                break;
            case Fighter.M_A2:
                fx("vs1", x + d * 80f, y - 200f, 2.6f, 3.1f, 10, fl, true, idx);
                break;
            case Fighter.M_A3:
                fx("vs0", x + d * 120f, y - 110f, 2.6f, 3.2f, 10, fl, true, idx);
                break;
            case Fighter.M_B:
                if (fi == 1) fx("vs2", x + d * 90f, y - 210f, 2.6f, 3.1f, 10, fl, true, idx);
                else fx("vs3", x + d * 120f, y - 120f, 2.4f, 3.1f, 11, fl, true, idx);
                break;
            case Fighter.M_D:
                if (fi == 1) fx("vs2", x + d * 90f, y - 210f, 2.6f, 3.2f, 10, fl, true, idx);
                else if (fi == 2) fx("vs3", x + d * 120f, y - 120f, 2.4f, 3.2f, 11, fl, true, idx);
                else {
                    fx("vs6", x + d * 190f, y - 140f, 2.4f, 3.6f, 12, fl, true, idx);
                    fx("vi6", x + d * 280f, y - 140f, 2.0f, 3.6f, 12, fl, true, idx);
                    fx("vi5", x + d * 300f, y - 140f, 1.6f, 3.0f, 10, fl, true, idx);
                }
                break;
            case Fighter.M_AIR:
                fx("vs2", x + d * 100f, y - 110f, 2.4f, 3.0f, 10, fl, true, idx);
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

    /** Tombol menu (koordinat dunia); area sentuh disimpan dalam piksel layar. */
    private void button(Canvas c, int id, String label, float cx, float cy, float w, float h, int col) {
        float sk = h * 0.25f;
        path.reset();
        path.moveTo(cx - w / 2f + sk, cy - h / 2f);
        path.lineTo(cx + w / 2f + sk, cy - h / 2f);
        path.lineTo(cx + w / 2f - sk, cy + h / 2f);
        path.lineTo(cx - w / 2f - sk, cy + h / 2f);
        path.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(col);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3f);
        p.setColor(0xFFFFFFFF);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        txt(c, label, cx, cy + h * 0.17f, h * 0.5f, 0xFFFFFFFF, Paint.Align.CENTER);
        Btn b = new Btn();
        b.x = (cx - w / 2f - sk) * sc;
        b.y = (cy - h / 2f) * sc;
        b.w = (w + 2f * sk) * sc;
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
        drawGround(c);
        drawFighters(c);
        drawProjs(c);
        drawFx(c);
        drawParts(c);
        c.restore();
        c.save();
        c.scale(sc, sc);
        if (screen == TITLE) drawTitle(c);
        else drawHud(c);
        c.restore();
        if (screen == PLAY) drawControls(c);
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
        c.drawRect(-60f, 0, viewW + 60f, Fighter.GROUND, p);
        p.setShader(null);
        p.setColor(0xFFFFFFFF);
        for (int i = 0; i < 80; i++) {
            float sx = stars[i * 3] % viewW;
            p.setAlpha(120 + (i * 37) % 120);
            c.drawCircle(sx, stars[i * 3 + 1], stars[i * 3 + 2], p);
        }
        p.setAlpha(255);
        p.setShader(moonShader);
        c.drawRect(0, 0, viewW, Fighter.GROUND, p);
        p.setShader(null);
        for (float[] b : bld) {
            if (b == null) continue;
            boolean front = b[3] > 0.5f;
            float par = -(camx - STAGE_C) * (front ? 0.2f : 0.09f);
            c.save();
            c.translate(par, 0);
            p.setColor(front ? 0xFF14081F : 0xFF22103A);
            float top = Fighter.GROUND - b[2] - (front ? 0f : 60f);
            c.drawRect(b[0], top, b[0] + b[1], Fighter.GROUND, p);
            p.setColor(front ? 0xFFFFC870 : 0xFFB08CFF);
            for (int yy = 0; yy < (int) (b[2] / 36f); yy++) {
                for (int xx = 0; xx < (int) (b[1] / 30f); xx++) {
                    if (((int) b[0] * 7 + yy * 13 + xx * 29) % 5 == 0) {
                        p.setAlpha(front ? 200 : 110);
                        c.drawRect(b[0] + 10f + xx * 30f, top + 14f + yy * 36f, b[0] + 22f + xx * 30f, top + 30f + yy * 36f, p);
                    }
                }
            }
            p.setAlpha(255);
            c.restore();
        }
        p.setStyle(Paint.Style.FILL);
    }

    private void drawGround(Canvas c) {
        float x0 = STAGE_C - 2600f, x1 = STAGE_C + 2600f;
        p.setStyle(Paint.Style.FILL);
        p.setShader(groundShader);
        c.drawRect(x0, Fighter.GROUND, x1, VH + 250f, p);
        p.setShader(null);
        p.setColor(0x66FF70A0);
        c.drawRect(x0, Fighter.GROUND, x1, Fighter.GROUND + 4f, p);
        p.setColor(0x22FFFFFF);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f);
        for (int i = -24; i < 25; i++) {
            float bx = STAGE_C + i * 110f;
            path.reset();
            path.moveTo(bx, Fighter.GROUND + 4f);
            path.lineTo(STAGE_C + (bx - STAGE_C) * 3.2f, VH + 250f);
            c.drawPath(path, p);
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
        drawFighter(c, p1, 0);
        drawFighter(c, p2, 1);
    }

    private void drawFighter(Canvas c, Fighter f, int idx) {
        // bayangan
        float hgt = Math.max(0f, Fighter.GROUND - f.y);
        float sw2 = Math.max(30f, 85f - hgt * 0.15f);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x66000000);
        c.drawOval(f.x - sw2, Fighter.GROUND - 8f, f.x + sw2, Fighter.GROUND + 12f, p);
        boolean ultAura = f.state == Fighter.ATK && f.mv == Fighter.M_D && f.tick < 34;
        if (ultAura) {
            c.save();
            c.translate(f.x, f.y - 130f);
            c.rotate(f.anim * 9f);
            fxAdd[idx].setAlpha(140);
            atlas.draw(c, "vs5", 0f, 0f, 2.6f + (f.tick % 6) * 0.05f, false, fxAdd[idx]);
            fxAdd[idx].setAlpha(255);
            c.restore();
        }
        for (int i = 0; i < 8; i++) {
            if (f.tAge[i] >= 14 || f.tFrame[i] == null) continue;
            ghost[idx].setAlpha((int) ((1f - f.tAge[i] / 14f) * 120f));
            spriteAt(c, f.tFrame[i], f.tx[i], f.ty[i], f.tsx[i], f.tsy[i], f.trot[i], false, f.tface[i] < 0, ghost[idx]);
        }
        boolean blink = f.inv > 0 && f.state != Fighter.ATK && (f.anim & 2) == 0 && f.state != Fighter.DASH && f.state != Fighter.KO;
        if (!blink) {
            boolean pv = f.state == Fighter.LAUNCH || f.state == Fighter.DOWN || f.state == Fighter.KO;
            if (f.prevFrame != null && f.frameT < 4 && f.state != Fighter.KO) {
                prevP[idx].setAlpha((int) ((1f - f.frameT / 4f) * 170f));
                spriteAt(c, f.prevFrame, f.x + f.jit, f.y + f.voy, f.vsx, f.vsy, f.vrot, pv, f.face < 0, prevP[idx]);
            }
            Paint pp = spr[idx * 2 + (f.flash > 0 ? 1 : 0)];
            spriteAt(c, f.frame(), f.x + f.jit, f.y + f.voy, f.vsx, f.vsy, f.vrot, pv, f.face < 0, pp);
        }
        if (f.guarding || f.state == Fighter.BLOCK) {
            addP.setStyle(Paint.Style.STROKE);
            addP.setStrokeWidth(10f);
            addP.setColor(f.state == Fighter.BLOCK ? 0xFF60A0FF : 0xFF203860);
            float sx = f.x + f.face * 46f;
            c.drawArc(sx - 70f, f.y - 270f, sx + 70f, f.y - 10f, f.face > 0 ? -70f : 110f, 140f, false, addP);
            addP.setStyle(Paint.Style.FILL);
        }
    }

    private void drawProjs(Canvas c) {
        for (Proj j : projs) {
            boolean fl = j.vx < 0;
            float d = fl ? -1f : 1f;
            fxAdd[j.owner].setAlpha(150);
            atlas.draw(c, "vi0", j.x - d * 120f, j.y, 2.4f, fl, fxAdd[j.owner]);
            fxAdd[j.owner].setAlpha(255);
            atlas.draw(c, "vs0", j.x, j.y, 2.6f, fl, fxAdd[j.owner]);
        }
    }

    private void drawFx(Canvas c) {
        for (Fx v : fxs) {
            float a = v.life / (float) v.max;
            Paint pp = v.add ? fxAdd[v.idx] : fxNorm[v.idx];
            pp.setAlpha((int) (255f * Math.min(1f, a * 1.8f)));
            atlas.draw(c, v.n, v.x, v.y, v.s0 + (v.s1 - v.s0) * (1f - a), v.flip, pp);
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

    private void bar(Canvas c, float x, float y, float w, float h, float frac, int col, boolean right, int bg) {
        float s = h * 0.5f;
        frac = Math.max(0f, Math.min(1f, frac));
        p.setStyle(Paint.Style.FILL);
        p.setColor(bg);
        para(c, x, y, w, h, s);
        if (frac > 0f) {
            p.setColor(col);
            if (right) para(c, x + w * (1f - frac), y, w * frac, h, s);
            else para(c, x, y, w * frac, h, s);
        }
    }

    private void para(Canvas c, float x, float y, float w, float h, float s) {
        path.reset();
        path.moveTo(x + s, y);
        path.lineTo(x + w + s, y);
        path.lineTo(x + w, y + h);
        path.lineTo(x, y + h);
        path.close();
        c.drawPath(path, p);
    }

    private void drawHud(Canvas c) {
        float mid = viewW / 2f;
        float bw = Math.min(640f, mid - 210f);
        // potret
        portrait(c, p1, 0, 22f, 18f);
        portrait(c, p2, 1, viewW - 142f, 18f);
        // HP
        float hy = 30f;
        bar(c, 160f, hy, bw, 34f, lag1 / Fighter.MAXHP, 0xFFFFE070, false, 0xAA000000);
        bar(c, 160f, hy, bw, 34f, p1.hp / Fighter.MAXHP, p1.hp < 250f ? 0xFFFF4050 : 0xFF40E0A0, false, 0x00000000);
        bar(c, viewW - 160f - bw, hy, bw, 34f, lag2 / Fighter.MAXHP, 0xFFFFE070, true, 0xAA000000);
        bar(c, viewW - 160f - bw, hy, bw, 34f, p2.hp / Fighter.MAXHP, p2.hp < 250f ? 0xFFFF4050 : 0xFF40E0A0, true, 0x00000000);
        // meter
        int mc1 = p1.meter >= 100f ? 0xFFFF60E0 : 0xFFB070FF;
        int mc2 = p2.meter >= 100f ? 0xFFFF60E0 : 0xFFB070FF;
        bar(c, 150f, 74f, bw * 0.6f, 14f, p1.meter / 100f, mc1, false, 0x99000000);
        bar(c, viewW - 150f - bw * 0.6f, 74f, bw * 0.6f, 14f, p2.meter / 100f, mc2, true, 0x99000000);
        txt(c, "ROSE", 168f, 112f, 26f, 0xFFFFFFFF, Paint.Align.LEFT);
        txt(c, "SHADE", viewW - 168f, 112f, 26f, 0xFFFFFFFF, Paint.Align.RIGHT);
        // waktu
        txt(c, String.valueOf(Math.max(0, (timer + 59) / 60)), mid, 82f, 64f, 0xFFFFFFFF, Paint.Align.CENTER);
        for (int i = 0; i < 2; i++) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(i < p1.wins ? 0xFFFFD060 : 0x66000000);
            c.drawCircle(mid - 48f - i * 26f, 112f, 9f, p);
            p.setColor(i < p2.wins ? 0xFFFFD060 : 0x66000000);
            c.drawCircle(mid + 48f + i * 26f, 112f, 9f, p);
        }
        if (phase != MATCHEND) button(c, 20, "II", mid, 168f, 90f, 44f, 0x99301850);
        // kombo
        if (p1.combo >= 2) txt(c, p1.combo + " HIT", 40f, 250f, 54f, 0xFFFFD060, Paint.Align.LEFT);
        if (p2.combo >= 2) txt(c, p2.combo + " HIT", viewW - 40f, 250f, 54f, 0xFFFFD060, Paint.Align.RIGHT);
        // pengumuman
        if (phase == INTRO) {
            if (pt < 55) txt(c, "ROUND " + round, mid, 400f, 120f, 0xFFFFFFFF, Paint.Align.CENTER);
            else txt(c, "FIGHT!", mid, 400f, 140f, 0xFFFF5060, Paint.Align.CENTER);
        } else if (phase == KOWAIT) {
            String s = resultKind == 1 ? "TIME UP" : "K.O.";
            if (roundWinner == 2 && resultKind == 1) s = "DRAW";
            txt(c, s, mid, 400f, 170f, 0xFFFF5060, Paint.Align.CENTER);
        }
        if (ultBanner > 0) {
            float a = Math.min(1f, ultBanner / 20f);
            tp.setAlpha((int) (a * 255));
            txt(c, "ULTIMATE", mid, 300f, 110f, 0xFFFF80C0, Paint.Align.CENTER);
            tp.setAlpha(255);
        }
        if (phase == MATCHEND) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xAA000000);
            c.drawRect(0, 0, viewW, VH, p);
            String s = p1.wins > p2.wins ? "YOU WIN!" : p2.wins > p1.wins ? "YOU LOSE" : "DRAW";
            txt(c, s, mid, 360f, 150f, p1.wins > p2.wins ? 0xFFFFD060 : 0xFFFF5060, Paint.Align.CENTER);
            button(c, 22, "REMATCH", mid, 520f, 360f, 84f, 0xCC8A2050);
            button(c, 23, "MENU", mid, 640f, 360f, 84f, 0xCC30205A);
        } else if (paused) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xBB000000);
            c.drawRect(0, 0, viewW, VH, p);
            txt(c, "PAUSE", mid, 280f, 110f, 0xFFFFFFFF, Paint.Align.CENTER);
            button(c, 21, "RESUME", mid, 400f, 360f, 84f, 0xCC8A2050);
            button(c, 22, "RESTART", mid, 520f, 360f, 84f, 0xCC30205A);
            button(c, 23, "MENU", mid, 640f, 360f, 84f, 0xCC30205A);
        }
    }

    private void portrait(Canvas c, Fighter f, int idx, float x, float y) {
        boolean hurt = f.flash > 0 || f.hp < 250f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xCC1A0C2C);
        c.drawRect(x - 4f, y - 4f, x + 128f, y + 128f, p);
        Paint pp = spr[idx * 2];
        c.save();
        if (idx == 1) c.scale(-1f, 1f, x + 62f, y);
        atlas.drawBox(c, hurt ? "face1" : "face0", x, y, 124f, 124f, pp);
        c.restore();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4f);
        p.setColor(idx == 0 ? 0xFFFF7090 : 0xFF70C8FF);
        c.drawRect(x - 4f, y - 4f, x + 128f, y + 128f, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawTitle(Canvas c) {
        float mid = viewW / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x55000000);
        c.drawRect(0, 0, viewW, VH, p);
        txt(c, "LUNAR CLASH", mid, 200f, 150f, 0xFFFFFFFF, Paint.Align.CENTER);
        txt(c, "ROSE  vs  SHADE", mid, 270f, 44f, 0xFFFF90B0, Paint.Align.CENTER);
        button(c, 1, "START", mid, 450f, 380f, 90f, 0xCC8A2050);
        String[] dn = {"EASY", "NORMAL", "HARD"};
        button(c, 2, "AI: " + dn[diff], mid, 570f, 380f, 76f, 0xCC30205A);
        button(c, 3, soundOn ? "SOUND: ON" : "SOUND: OFF", mid, 670f, 380f, 76f, 0xCC30205A);
        txt(c, "A A A = kombo   C = tembakan   D = ultimate (meter penuh)", mid, 800f, 30f, 0xFFFFFFFF, Paint.Align.CENTER);
    }

    private void drawControls(Canvas c) {
        float[] k = ctl();
        String[] lb = {"", "", "", "A", "B", "C", "D", "DASH", "GUARD"};
        int[] col = {0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFF8090, 0xFFFFB050, 0xFF60D8FF, 0xFFFF70E0, 0xFF80FF90, 0xFF80A0FF};
        int h = held;
        for (int i = 0; i < Fighter.NB; i++) {
            float x = k[i * 3], y = k[i * 3 + 1], r = k[i * 3 + 2];
            boolean on = (h >> i & 1) != 0;
            boolean ready = i == 6 && p1.meter >= 100f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(on ? 0x88FFFFFF : 0x44000000);
            c.drawCircle(x, y, r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(ready ? r * 0.12f : r * 0.07f);
            p.setColor(col[i]);
            p.setAlpha(ready ? 255 : on ? 255 : 170);
            c.drawCircle(x, y, r, p);
            p.setAlpha(255);
            p.setStyle(Paint.Style.FILL);
            p.setColor(on ? 0xFF000000 : 0xDDFFFFFF);
            if (i < 3) {
                float s = r * 0.42f;
                path.reset();
                if (i == 0) {
                    path.moveTo(x - s, y);
                    path.lineTo(x + s * 0.8f, y - s);
                    path.lineTo(x + s * 0.8f, y + s);
                } else if (i == 1) {
                    path.moveTo(x + s, y);
                    path.lineTo(x - s * 0.8f, y - s);
                    path.lineTo(x - s * 0.8f, y + s);
                } else {
                    path.moveTo(x, y - s);
                    path.lineTo(x - s, y + s * 0.8f);
                    path.lineTo(x + s, y + s * 0.8f);
                }
                path.close();
                c.drawPath(path, p);
            } else {
                float ts = i >= 7 ? r * 0.42f : r * 0.9f;
                tp.setTextAlign(Paint.Align.CENTER);
                tp.setStyle(Paint.Style.FILL);
                tp.setTextSize(ts);
                tp.setColor(on ? 0xFF000000 : 0xFFFFFFFF);
                c.drawText(lb[i], x, y + ts * 0.35f, tp);
            }
        }
    }
}
