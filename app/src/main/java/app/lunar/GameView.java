package app.lunar;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Papan permainan: loop, input sentuh, arena, HUD, dan menu. */
final class GameView extends SurfaceView implements SurfaceHolder.Callback, Runnable {
    static final int TITLE = 0, SELECT = 1, PLAY = 2;
    static final int INTRO = 0, FIGHT = 1, KOWAIT = 2, MATCHEND = 3;
    static final float VH = 900f;

    final Snd snd = new Snd();
    final Atlas atlas = new Atlas();
    private Paint addP, spP;
    final Random rnd = new Random();
    int hitstop;
    float stageL, stageR, viewW = 1600f;

    private final SharedPreferences prefs;
    private Thread thread;
    private volatile boolean running, surfaceOk;
    private int sw = 1280, sh = 720;
    private float sc = 0.8f;

    private int screen = TITLE, phase = INTRO, phaseT;
    private boolean paused;
    private int diff = 1;
    private boolean soundOn = true;
    private int myChar = 0;
    private Fighter p1, p2, tA, tB;
    private final int[] wins = new int[2];
    private int round = 1, timer, frame, koT, winner = -1;
    private float shake, flashA;
    private int flashCol = 0xFFFFFFFF;
    private float disp1 = 1000f, disp2 = 1000f;
    private int comboN, comboT, comboSide;
    private float comboDmg;

    private volatile int held, prevHeld;
    private final ConcurrentLinkedQueue<float[]> taps = new ConcurrentLinkedQueue<>();

    private static final class Proj {
        float x, y, vx;
        Fighter owner;
        Move m;
        int life;
    }

    private static final class Part {
        float x, y, vx, vy, life, max, size;
        int color;
        boolean glow;
    }

    private static final class Fx {
        String name;
        float x, y, s, life, max;
        boolean add, flip;
    }

    private final List<Fx> fxs = new ArrayList<>();
    private int burst0, burst1, lastDirL = -99, lastDirR = -99;
    private boolean full0, full1;

    void spawnFx(String name, float x, float y, float s, int life, boolean add) {
        if (!atlas.has(name) || fxs.size() > 30) return;
        Fx f = new Fx();
        f.name = name;
        f.x = x;
        f.y = y;
        f.s = s;
        f.life = life;
        f.max = life;
        f.add = add;
        f.flip = rnd.nextBoolean();
        fxs.add(f);
    }

    private static final class Btn {
        float x, y, w, h;
        int id;
    }

    private final List<Proj> projs = new ArrayList<>();
    private final List<Part> parts = new ArrayList<>();
    private List<Btn> btns = new ArrayList<>();
    private final List<Btn> nextBtns = new ArrayList<>();

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private Shader skyShader, moonShader, groundShader;
    private float[][] bld;
    private float[] stars;

    GameView(Context c) {
        super(c);
        getHolder().addCallback(this);
        prefs = c.getSharedPreferences("lunar", Context.MODE_PRIVATE);
        diff = prefs.getInt("diff", 1);
        soundOn = prefs.getBoolean("sound", true);
        tp.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC));
        p1 = new Fighter(0);
        p2 = new Fighter(1);
        p1.opp = p2;
        p2.opp = p1;
        atlas.load(c);
        addP = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        addP.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        spP = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        snd.init();
        applySound();
        tA = new Fighter(0);
        tB = new Fighter(1);
        tA.opp = tB;
        tB.opp = tA;
        initScenery();
        setupTitleFighters();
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
        if (screen == PLAY && phase != MATCHEND) paused = true;
    }

    void destroy() {
        snd.release();
    }

    boolean onBack() {
        if (screen == PLAY) {
            if (paused) {
                screen = TITLE;
                paused = false;
                setupTitleFighters();
            } else {
                paused = true;
            }
            return true;
        }
        if (screen == SELECT) {
            screen = TITLE;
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
        stageL = viewW / 2f - 700f;
        stageR = viewW / 2f + 700f;
        makeShaders();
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
    private float[] ctl() {
        float u = sh * 0.15f;
        return new float[]{
                0.95f * u, sh - 1.0f * u, 0.6f * u,         // kiri
                3.55f * u, sh - 1.0f * u, 0.6f * u,         // kanan
                2.25f * u, sh - 2.4f * u, 0.6f * u,         // lompat
                sw - 2.9f * u, sh - 1.0f * u, 0.62f * u,    // A
                sw - 1.4f * u, sh - 1.0f * u, 0.62f * u,    // B
                sw - 2.9f * u, sh - 2.45f * u, 0.62f * u,   // C
                sw - 1.4f * u, sh - 2.45f * u, 0.62f * u,   // D
                2.25f * u, sh - 1.0f * u, 0.6f * u};        // jongkok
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
                for (int k = 0; k < 8; k++) {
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
                screen = SELECT;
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
            case 10:
            case 11:
                myChar = id - 10;
                startMatch();
                break;
            case 20:
                paused = !paused;
                break;
            case 21:
                paused = false;
                break;
            case 22:
                paused = false;
                screen = TITLE;
                setupTitleFighters();
                break;
            case 23:
                startMatch();
                break;
            case 24:
                screen = SELECT;
                break;
            case 25:
                screen = TITLE;
                setupTitleFighters();
                break;
            default:
                break;
        }
    }

    // ===== alur pertandingan =====
    private void setupTitleFighters() {
        tA.reset(viewW / 2f - 700f, 1);
        tB.reset(viewW / 2f + 700f, -1);
    }

    private void startMatch() {
        screen = PLAY;
        paused = false;
        wins[0] = wins[1] = 0;
        round = 1;
        // pemain selalu p1; lawan adalah karakter lain
        p1 = new Fighter(myChar);
        p2 = new Fighter(1 - myChar);
        p1.opp = p2;
        p2.opp = p1;
        startRound();
    }

    private void startRound() {
        float cx = viewW / 2f;
        p1.reset(cx - 320f, 1);
        p2.reset(cx + 320f, -1);
        projs.clear();
        parts.clear();
        fxs.clear();
        burst0 = burst1 = 0;
        full0 = full1 = false;
        timer = 99 * 60;
        phase = INTRO;
        phaseT = 0;
        winner = -1;
        disp1 = disp2 = 1000f;
        comboN = 0;
        comboT = 0;
        snd.play(Snd.BELL);
    }

    private void endRound(int w) {
        winner = w;
        phase = KOWAIT;
        koT = 0;
        if (w >= 0) {
            snd.play(Snd.KO);
            hitstop = 24;
            flash(0.9f, 0xFFFFFFFF);
            shake = 22f;
        }
    }

    // ===== dipanggil oleh Fighter =====
    void flash(float a, int col) {
        flashA = a;
        flashCol = col;
    }

    void landed(Fighter f) {
        snd.play(Snd.LAND);
        for (int i = 0; i < 5; i++) addPart(f.x + (rnd.nextFloat() - 0.5f) * 60, Fighter.GROUND - 4, (rnd.nextFloat() - 0.5f) * 6, -rnd.nextFloat() * 2, 18, 8, 0xFFB8A0C8, false);
    }

    void addPart(float x, float y, float vx, float vy, float life, float size, int col, boolean glow) {
        if (parts.size() > 400) return;
        Part q = new Part();
        q.x = x;
        q.y = y;
        q.vx = vx;
        q.vy = vy;
        q.life = life;
        q.max = life;
        q.size = size;
        q.color = col;
        q.glow = glow;
        parts.add(q);
    }

    void spark(float x, float y, int n, int col, float speed) {
        for (int i = 0; i < n; i++) {
            double a = rnd.nextDouble() * Math.PI * 2;
            float s = speed * (0.4f + rnd.nextFloat());
            addPart(x, y, (float) Math.cos(a) * s, (float) Math.sin(a) * s, 14 + rnd.nextInt(14), 5 + rnd.nextFloat() * 6, col, true);
        }
    }

    void spawnProj(Fighter f, Move m) {
        Proj q = new Proj();
        q.owner = f;
        q.m = m;
        q.x = f.x + f.face * 80f;
        q.y = f.y - 118f;
        q.vx = f.face * m.speed;
        q.life = m.life;
        projs.add(q);
        snd.play(Snd.PROJ);
    }

    void beamFx(Fighter f, Move m) {
        snd.play(Snd.BEAM);
        shake = Math.max(shake, 6f);
        for (int i = 0; i < 6; i++) {
            addPart(f.x + f.face * (100 + rnd.nextFloat() * 1100), f.y - 70 - rnd.nextFloat() * 110, (rnd.nextFloat() - 0.5f) * 3, -2 - rnd.nextFloat() * 3, 24, 7, 0xFFFFA0F0, true);
        }
    }

    boolean checkMeleeHit(Fighter att, Fighter def, Move m) {
        if (def.state == Fighter.KO) return false;
        float x1 = att.x + att.face * 20f, x2 = att.x + att.face * (20f + m.reach);
        float lo = Math.min(x1, x2), hi = Math.max(x1, x2);
        float top = att.y + m.hy0, bot = att.y + m.hy1;
        if (hi < def.x - 42f || lo > def.x + 42f) return false;
        if (bot < def.y - def.hurtH() || top > def.y) return false;
        float hx = Math.max(lo, Math.min(hi, def.x)) ;
        hit(att, def, m, hx, def.y - 110f);
        return true;
    }

    private void hit(Fighter att, Fighter def, Move m, float hx, float hy) {
        boolean block = def.grounded() && (def.state == Fighter.IDLE || def.state == Fighter.WALK || def.state == Fighter.BLOCK
                || def.state == Fighter.CROUCH) && def.holdingBack(att);
        int dir = def.x >= att.x ? 1 : -1;
        if (block) {
            def.blockLow = def.state == Fighter.CROUCH || (def.state == Fighter.BLOCK && def.blockLow && def.d);
            spawnFx("fxElec", hx, hy, 0.4f, 10, true);
            def.state = Fighter.BLOCK;
            def.t = 0;
            def.stun = m.stunBlock;
            def.vx = dir * m.push * 0.9f;
            float chip = Math.max(1f, m.dmg * 0.08f);
            def.hp = Math.max(1f, def.hp - chip);
            att.meter = Math.min(100f, att.meter + 2f);
            def.meter = Math.min(100f, def.meter + 3f);
            spark(hx, hy, 8, 0xFF9AD8FF, 7f);
            snd.play(Snd.BLOCK);
            hitstop = Math.max(hitstop, 4);
            if (!m.proj) att.vx = -dir * 4f;
            shake = Math.max(shake, 3f);
            return;
        }
        float scale = Math.max(0.3f, 1f - 0.13f * def.combo);
        float dmg = m.dmg * scale;
        def.hp -= dmg;
        def.combo++;
        def.comboTimer = 9999;
        def.state = Fighter.HIT;
        def.t = 0;
        def.stun = m.stunHit;
        def.mv = null;
        def.vx = dir * m.push;
        if (m.launch != 0f || !def.grounded()) {
            def.vy = m.launch != 0f ? m.launch : -6f;
            def.y -= 1f;
        }
        def.flashT = 12;
        att.meter = Math.min(100f, att.meter + 6f + m.rank * 3f);
        def.meter = Math.min(100f, def.meter + 3f);
        hitstop = Math.max(hitstop, m.hitstop);
        shake = Math.max(shake, 4f + m.hitstop * 0.7f);
        snd.play(m.rank >= 1 ? Snd.HIT2 : Snd.HIT);
        spark(hx, hy, 12 + m.rank * 6, m.rank >= 2 ? 0xFFFFE070 : 0xFFFF5060, 9f + m.rank * 2);
        spark(hx, hy, 6, 0xFFFFFFFF, 6f);
        if (m.cost > 0f) {
            spawnFx("ul2", hx, hy + 60f, 1.1f, 26, true);
            spawnFx("fxBurst", hx, hy, 1.1f, 22, true);
        } else if (m.rank >= 1) {
            spawnFx("fxBurst", hx, hy, 0.5f + 0.1f * m.rank, 16, true);
            if (m.proj) {
                spawnFx("fxSpike", def.x, Fighter.GROUND + 8f, 0.7f, 26, true);
                spawnFx("sp4", def.x, Fighter.GROUND + 8f, 0.55f, 24, true);
            }
        } else {
            spawnFx(rnd.nextBoolean() ? "fxScr1" : "fxScr2", hx, hy, 0.55f, 12, true);
        }
        comboN = def.combo;
        comboT = 100;
        comboSide = att == p1 ? 0 : 1;
        comboDmg = comboN == 1 ? dmg : comboDmg + dmg;
        vibrate(m.rank >= 2 ? 40 : 15, def == p1);
        if (def.hp <= 0f) {
            def.hp = 0f;
            def.state = Fighter.KO;
            def.t = 0;
            def.vy = -15f;
            def.y -= 1f;
            def.vx = dir * (m.push + 6f);
            spawnFx("fxBurst", def.x, def.y - 110f, 1.6f, 30, true);
            if (phase == FIGHT) endRound(att == p1 ? 0 : 1);
        }
    }

    private void vibrate(int ms, boolean mine) {
        if (!mine) return;
        try {
            Vibrator v = (Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null && v.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
                else v.vibrate(ms);
            }
        } catch (Throwable e) {
            // abaikan
        }
    }

    // ===== logika per frame =====
    private void step() {
        processTaps();
        frame++;
        updateAmbient();
        if (screen != PLAY) {
            tA.time++;
            tB.time++;
            return;
        }
        if (paused) return;
        if (flashA > 0) flashA = Math.max(0f, flashA - 0.05f);
        if (shake > 0) shake = Math.max(0f, shake - 1.2f);
        if (comboT > 0) comboT--;
        // partikel
        for (int i = parts.size() - 1; i >= 0; i--) {
            Part q = parts.get(i);
            q.x += q.vx;
            q.y += q.vy;
            q.vy += q.glow ? 0.25f : 0.1f;
            q.vx *= 0.97f;
            if (--q.life <= 0) parts.remove(i);
        }
        for (int i = fxs.size() - 1; i >= 0; i--) {
            if (--fxs.get(i).life <= 0) fxs.remove(i);
        }
        if (burst0 > 0) burst0--;
        if (burst1 > 0) burst1--;
        if (p1.meter >= 100f && !full0) burst0 = 100;
        if (p2.meter >= 100f && !full1) burst1 = 100;
        full0 = p1.meter >= 100f;
        full1 = p2.meter >= 100f;
        if (hitstop > 0) {
            hitstop--;
            return;
        }
        int h = held;
        int edge = h & ~prevHeld;
        prevHeld = h;
        if (phase == INTRO) {
            phaseT++;
            p1.update(this);
            p2.update(this);
            if (phaseT == 100) snd.play(Snd.SWING2);
            if (phaseT >= 150) phase = FIGHT;
        } else if (phase == FIGHT) {
            p1.l = (h & 1) != 0;
            p1.r = (h & 2) != 0;
            p1.u = (h & 4) != 0;
            p1.d = (h & 128) != 0;
            if ((edge & 1) != 0) {
                if (frame - lastDirL < 14) p1.dash(-1, this);
                lastDirL = frame;
            }
            if ((edge & 2) != 0) {
                if (frame - lastDirR < 14) p1.dash(1, this);
                lastDirR = frame;
            }
            if ((edge & 8) != 0) p1.pressA();
            if ((edge & 16) != 0) p1.pressB();
            if ((edge & 32) != 0) p1.pressC();
            if ((edge & 64) != 0) p1.pressD();
            p2.ai(this, diff);
            p1.update(this);
            p2.update(this);
            separate();
            updateProjs();
            if (--timer <= 0 && phase == FIGHT) {
                if (p1.hp > p2.hp) endRound(0);
                else if (p2.hp > p1.hp) endRound(1);
                else endRound(-1);
            }
        } else if (phase == KOWAIT) {
            koT++;
            p1.l = p1.r = p1.u = p1.d = false;
            p2.l = p2.r = p2.u = p2.d = false;
            if (koT % 3 == 0 || koT > 90) {
                p1.update(this);
                p2.update(this);
            }
            updateProjs();
            if (koT == 70 && winner >= 0) {
                Fighter w = winner == 0 ? p1 : p2;
                if (w.state != Fighter.KO) {
                    w.state = Fighter.WIN;
                    w.t = 0;
                }
            }
            if (koT > 200) {
                if (winner >= 0) wins[winner]++;
                if (wins[0] >= 2 || wins[1] >= 2) {
                    phase = MATCHEND;
                    phaseT = 0;
                } else {
                    round++;
                    startRound();
                }
            }
        } else if (phase == MATCHEND) {
            phaseT++;
            p1.update(this);
            p2.update(this);
        }
        disp1 += (p1.hp - disp1) * (disp1 > p1.hp ? 0.05f : 1f);
        disp2 += (p2.hp - disp2) * (disp2 > p2.hp ? 0.05f : 1f);
    }

    private void separate() {
        if (p1.grounded() && p2.grounded() && p1.state != Fighter.KO && p2.state != Fighter.KO) {
            float d = p2.x - p1.x;
            float min = 70f;
            if (Math.abs(d) < min) {
                float push = (min - Math.abs(d)) / 2f;
                float s = d >= 0 ? 1f : -1f;
                p1.x -= s * push;
                p2.x += s * push;
                p1.x = Math.max(stageL, Math.min(stageR, p1.x));
                p2.x = Math.max(stageL, Math.min(stageR, p2.x));
            }
        }
    }

    private void updateProjs() {
        for (int i = projs.size() - 1; i >= 0; i--) {
            Proj q = projs.get(i);
            q.x += q.vx;
            q.life--;
            boolean dead = q.life <= 0 || q.x < stageL - 200 || q.x > stageR + 200;
            if (frame % 2 == 0) addPart(q.x - q.vx * 2, q.y + (rnd.nextFloat() - 0.5f) * 30, 0, 0, 14, 8, q.owner.id == 0 ? 0xFF80E8FF : 0xFFFF80E0, true);
            Fighter def = q.owner.opp;
            if (!dead && def.state != Fighter.KO) {
                if (q.x > def.x - 42 - q.m.size * 0.5f && q.x < def.x + 42 + q.m.size * 0.5f && q.y > def.y - def.hurtH() && q.y < def.y + q.m.size * 0.2f) {
                    hit(q.owner, def, q.m, q.x, q.y);
                    dead = true;
                }
            }
            if (!dead) {
                for (int j = 0; j < projs.size(); j++) {
                    Proj o = projs.get(j);
                    if (o != q && o.owner != q.owner && Math.abs(o.x - q.x) < 50f) {
                        spark((o.x + q.x) / 2f, q.y, 14, 0xFFFFFFFF, 8f);
                        snd.play(Snd.BLOCK);
                        dead = true;
                        o.life = 0;
                    }
                }
            }
            if (dead) projs.remove(i);
        }
    }

    // ===== latar =====
    private void initScenery() {
        Random r = new Random(9);
        bld = new float[3 * 40][];
        int k = 0;
        for (int layer = 0; layer < 3; layer++) {
            float x = -200;
            for (int i = 0; i < 40; i++) {
                float w = 90 + r.nextInt(150);
                float hgt = 120 + layer * 20 + r.nextInt(170 - layer * 20);
                bld[k++] = new float[]{layer, x, w, hgt, r.nextInt(3), r.nextFloat()};
                x += w + r.nextInt(20);
            }
        }
        stars = new float[90 * 3];
        for (int i = 0; i < 90; i++) {
            stars[i * 3] = r.nextFloat();
            stars[i * 3 + 1] = r.nextFloat() * 520f;
            stars[i * 3 + 2] = 1f + r.nextFloat() * 2f;
        }
    }

    private void makeShaders() {
        skyShader = new LinearGradient(0, 0, 0, 780, new int[]{0xFF07041A, 0xFF1E0A3C, 0xFF5A1658, 0xFF9A2A5A},
                new float[]{0f, 0.45f, 0.8f, 1f}, Shader.TileMode.CLAMP);
        moonShader = new RadialGradient(viewW / 2f, 280, 340, new int[]{0x99FF8090, 0x33C02060, 0x00000000},
                new float[]{0.35f, 0.65f, 1f}, Shader.TileMode.CLAMP);
        groundShader = new LinearGradient(0, Fighter.GROUND, 0, VH, 0xFF2A1630, 0xFF0A0510, Shader.TileMode.CLAMP);
    }

    private void updateAmbient() {
        if (frame % 6 == 0 && parts.size() < 120) {
            addPart(rnd.nextFloat() * viewW, -10, -1.5f - rnd.nextFloat() * 1.5f, 1.2f + rnd.nextFloat() * 1.5f, 400, 4 + rnd.nextFloat() * 3, 0xFFFF9AC0, false);
        }
    }

    private void drawBg(Canvas c, float camX) {
        p.setShader(skyShader);
        p.setStyle(Paint.Style.FILL);
        c.drawRect(-200, -100, viewW + 200, VH + 100, p);
        p.setShader(null);
        p.setColor(0xFFFFFFFF);
        for (int i = 0; i < 90; i++) {
            float tw = 0.5f + 0.5f * (float) Math.sin(frame * 0.05f + i);
            p.setAlpha((int) (80 + 150 * tw));
            c.drawCircle(stars[i * 3] * viewW, stars[i * 3 + 1], stars[i * 3 + 2], p);
        }
        p.setAlpha(255);
        // bulan merah
        p.setShader(moonShader);
        c.drawCircle(viewW / 2f - camX * 0.02f, 280, 340, p);
        p.setShader(null);
        float mx = viewW / 2f - camX * 0.02f;
        p.setColor(0xFFFF7A86);
        c.drawCircle(mx, 280, 150, p);
        p.setColor(0xFFE05068);
        c.drawCircle(mx - 40, 250, 26, p);
        c.drawCircle(mx + 52, 300, 34, p);
        c.drawCircle(mx + 10, 220, 14, p);
        // gedung tiga lapis
        int[] cols = {0xFF2A1240, 0xFF1C0C30, 0xFF110620};
        float[] par = {0.05f, 0.1f, 0.18f};
        float[] base = {640f, 700f, 760f};
        for (int i = 0; i < bld.length; i++) {
            float[] b = bld[i];
            int layer = (int) b[0];
            float x = b[1] - camX * par[layer] + (viewW - 1600f) / 2f * 0.5f;
            float top = base[layer] - b[3];
            p.setColor(cols[layer]);
            c.drawRect(x, top, x + b[2], base[layer] + 80, p);
            if (b[4] == 1) {
                path.reset();
                path.moveTo(x - 8, top);
                path.lineTo(x + b[2] / 2f, top - 50);
                path.lineTo(x + b[2] + 8, top);
                path.close();
                c.drawPath(path, p);
            }
            if (layer >= 1) {
                p.setColor(layer == 1 ? 0xFF886040 : 0xFFE0B060);
                for (int wy = 0; wy < 5; wy++) {
                    for (int wx = 0; wx < 3; wx++) {
                        float f = (float) Math.sin(i * 7.1f + wx * 3.3f + wy * 1.7f);
                        if (f > 0.15f) c.drawRect(x + 12 + wx * 28, top + 18 + wy * 30, x + 24 + wx * 28, top + 34 + wy * 30, p);
                    }
                }
            }
        }
        // lantai
        p.setShader(groundShader);
        c.drawRect(-200, Fighter.GROUND, viewW + 200, VH + 100, p);
        p.setShader(null);
        p.setColor(0x55FF8090);
        c.drawRect(-200, Fighter.GROUND - 2, viewW + 200, Fighter.GROUND + 3, p);
        p.setColor(0x22FF6080);
        c.drawRect(mx - 50, Fighter.GROUND + 4, mx + 50, VH, p);
        p.setColor(0x22000000);
        for (int i = 0; i < 12; i++) {
            float y = Fighter.GROUND + 8 + i * i * 1.3f;
            c.drawRect(-200, y, viewW + 200, y + 2, p);
        }
    }

    // ===== gambar =====
    private void txt(Canvas c, String s, float x, float y, float size, int col, Paint.Align al) {
        tp.setTextSize(size);
        tp.setTextAlign(al);
        tp.setStyle(Paint.Style.STROKE);
        tp.setStrokeWidth(size * 0.12f);
        tp.setColor(0xFF000000);
        c.drawText(s, x, y, tp);
        tp.setStyle(Paint.Style.FILL);
        tp.setColor(col);
        c.drawText(s, x, y, tp);
    }

    private void button(Canvas c, String s, float cx, float cy, float w, float h, int id, boolean hot) {
        float x = cx - w / 2f, y = cy - h / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(hot ? 0xDD7A1030 : 0xCC140A24);
        path.reset();
        float sl = h * 0.25f;
        path.moveTo(x + sl, y);
        path.lineTo(x + w, y);
        path.lineTo(x + w - sl, y + h);
        path.lineTo(x, y + h);
        path.close();
        c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3f);
        p.setColor(0xFFFF4060);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        txt(c, s, cx, cy + h * 0.17f, h * 0.45f, 0xFFFFF0F0, Paint.Align.CENTER);
        Btn b = new Btn();
        b.x = x;
        b.y = y;
        b.w = w;
        b.h = h;
        b.id = id;
        nextBtns.add(b);
    }

    private void render(Canvas c) {
        nextBtns.clear();
        c.drawColor(0xFF000000);
        c.save();
        c.scale(sc, sc);
        float mid = (p1.x + p2.x) / 2f;
        float camX = mid - viewW / 2f;
        float sx = shake > 0 ? (rnd.nextFloat() - 0.5f) * shake : 0f;
        float sy = shake > 0 ? (rnd.nextFloat() - 0.5f) * shake : 0f;
        c.translate(sx, sy);
        drawBg(c, screen == PLAY ? camX : 0f);
        if (screen == PLAY) {
            float dist = Math.abs(p1.x - p2.x);
            float z = 1f + 0.08f * Math.max(0f, Math.min(1f, (700f - dist) / 500f));
            c.translate(viewW / 2f, 700f);
            c.scale(z, z);
            c.translate(-mid, -700f);
        }
        p1.shadow(c);
        p2.shadow(c);
        drawBeams(c);
        // yang sedang menyerang digambar di depan
        if (p1.state == Fighter.ATK) {
            p2.draw(c, this);
            p1.draw(c, this);
        } else {
            p1.draw(c, this);
            p2.draw(c, this);
        }
        drawProjs(c);
        drawParts(c);
        c.restore();
        if (flashA > 0) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(flashCol);
            p.setAlpha((int) (flashA * 255));
            c.drawRect(0, 0, sw, sh, p);
            p.setAlpha(255);
        }
        // vinyet
        p.setShader(new RadialGradient(sw / 2f, sh / 2f, sw * 0.65f, new int[]{0x00000000, 0x00000000, 0x99000000},
                new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, sw, sh, p);
        p.setShader(null);
        c.save();
        c.scale(sc, sc);
        if (screen == TITLE) drawTitle(c);
        else if (screen == SELECT) drawSelect(c);
        else drawHud(c);
        c.restore();
        if (screen == PLAY) drawControls(c);
        btns = new ArrayList<>(nextBtns);
    }

    private void drawBeams(Canvas c) {
        Fighter[] fs = {p1, p2};
        for (Fighter f : fs) {
            if (f.state != Fighter.ATK || f.mv == null || !f.mv.beam) continue;
            float ox = f.x + f.face * 70f, oy = f.y - 120f;
            if (f.t < f.mv.startup) {
                float k = f.t / (float) f.mv.startup;
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x55FF70E0);
                c.drawCircle(ox, oy, 20 + 60 * k, p);
                p.setColor(0xAAFFFFFF);
                c.drawCircle(ox, oy, 10 + 24 * k, p);
            } else if (f.t < f.mv.startup + f.mv.active) {
                int tt = f.t - f.mv.startup;
                float th = 90f * (float) Math.min(1.0, tt / 4.0) * (1f - Math.max(0f, (tt - 26) / 8f)) * (0.9f + 0.1f * (float) Math.sin(frame));
                float x2 = ox + f.face * 1700f;
                float lo = Math.min(ox, x2), hi = Math.max(ox, x2);
                int[] cs = {0x33FF50D0, 0x66FF80E8, 0xCCFFD0F8, 0xFFFFFFFF};
                float[] hs = {1.0f, 0.7f, 0.42f, 0.2f};
                p.setStyle(Paint.Style.FILL);
                for (int i = 0; i < 4; i++) {
                    p.setColor(cs[i]);
                    c.drawRect(lo, oy - th * hs[i], hi, oy + th * hs[i], p);
                }
                p.setColor(0xFFFFFFFF);
                c.drawCircle(ox, oy, th * 0.9f, p);
            }
        }
    }

    private void drawProjs(Canvas c) {
        p.setStyle(Paint.Style.FILL);
        for (Proj q : projs) {
            int f = q.owner.id;
            float s = q.m.size;
            if (f == 0 && atlas.has("fxCres")) {
                addP.setAlpha(255);
                atlas.drawCenter(c, "fxCres", q.x, q.y, 0.85f, 0.85f, q.vx < 0, addP);
            } else if (f == 0) {
                float d = q.vx > 0 ? 1f : -1f;
                path.reset();
                path.moveTo(q.x - d * 10, q.y - s * 1.6f);
                path.quadTo(q.x + d * s * 1.4f, q.y, q.x - d * 10, q.y + s * 1.6f);
                path.quadTo(q.x + d * s * 0.5f, q.y, q.x - d * 10, q.y - s * 1.6f);
                path.close();
                p.setColor(0x6650E0FF);
                c.save();
                c.scale(1.35f, 1.35f, q.x, q.y);
                c.drawPath(path, p);
                c.restore();
                p.setColor(0xFFB0F4FF);
                c.drawPath(path, p);
                p.setColor(0xFFFFFFFF);
                c.save();
                c.scale(0.6f, 0.6f, q.x, q.y);
                c.drawPath(path, p);
                c.restore();
            } else {
                p.setColor(0x44FF50D0);
                c.drawCircle(q.x, q.y, s * 1.3f, p);
                p.setColor(0x88FF80E8);
                c.drawCircle(q.x, q.y, s * 0.95f, p);
                p.setColor(0xFFFFC8F8);
                c.drawCircle(q.x, q.y, s * 0.6f, p);
                p.setColor(0xFFFFFFFF);
                c.drawCircle(q.x, q.y, s * 0.3f, p);
            }
        }
    }

    private void drawFx(Canvas c) {
        for (Fx f : fxs) {
            float k = f.life / f.max;
            float sc2 = f.s * (1.35f - 0.35f * k);
            Paint pt = f.add ? addP : spP;
            pt.setAlpha((int) (255 * Math.min(1f, k * 1.6f)));
            atlas.drawCenter(c, f.name, f.x, f.y, sc2, sc2, f.flip, pt);
        }
    }

    private void drawParts(Canvas c) {
        drawFx(c);
        p.setStyle(Paint.Style.FILL);
        for (Part q : parts) {
            float k = q.life / q.max;
            int a = (int) (255 * Math.min(1f, k * 1.5f));
            p.setColor((q.color & 0x00FFFFFF) | (a << 24));
            if (q.glow) {
                c.drawCircle(q.x, q.y, q.size * k, p);
            } else {
                c.drawRect(q.x - q.size / 2, q.y - q.size / 2, q.x + q.size / 2, q.y + q.size / 2, p);
            }
        }
    }

    private int hpColor(float k) {
        if (k > 0.5f) return 0xFF48E070;
        if (k > 0.25f) return 0xFFF0D030;
        return 0xFFFF3040;
    }

    private void bar(Canvas c, float x, float y, float w, float h, float k, float kd, boolean left, int col, int back) {
        p.setStyle(Paint.Style.FILL);
        float sl = 18f;
        p.setColor(0xCC000000);
        drawSlant(c, x - 4, y - 4, w + 8, h + 8, sl, left);
        p.setColor(back);
        drawSlant(c, x, y, w, h, sl, left);
        float wd = w * Math.max(0f, kd);
        p.setColor(0xFFFFF0A0);
        drawSlantFill(c, x, y, w, h, wd, sl, left);
        p.setColor(col);
        drawSlantFill(c, x, y, w, h, w * Math.max(0f, k), sl, left);
    }

    private void drawSlant(Canvas c, float x, float y, float w, float h, float sl, boolean left) {
        path.reset();
        if (left) {
            path.moveTo(x, y);
            path.lineTo(x + w, y);
            path.lineTo(x + w - sl, y + h);
            path.lineTo(x, y + h);
        } else {
            path.moveTo(x, y);
            path.lineTo(x + w, y);
            path.lineTo(x + w, y + h);
            path.lineTo(x + sl, y + h);
        }
        path.close();
        c.drawPath(path, p);
    }

    private void drawSlantFill(Canvas c, float x, float y, float w, float h, float wd, float sl, boolean left) {
        if (wd <= 1f) return;
        c.save();
        if (left) c.clipRect(x, y, x + wd, y + h);
        else c.clipRect(x + w - wd, y, x + w, y + h);
        drawSlant(c, x, y, w, h, sl, left);
        c.restore();
    }

    private void portrait(Canvas c, Fighter f, boolean left, float x, float y, float sz) {
        if (f.id == 0 && atlas.has("uiPort")) {
            boolean hurt = f.state == Fighter.HIT || f.state == Fighter.KO;
            float ph = sz * atlas.h("uiPort") / atlas.w("uiPort");
            c.save();
            if (!left) c.scale(-1f, 1f, x + sz / 2f, y);
            spP.setAlpha(255);
            atlas.drawBox(c, "uiPort", x, y, sz, ph, 0f, 1f, spP);
            if (hurt && atlas.has("face1")) {
                path.reset();
                path.addRoundRect(x + sz * 0.2f, y + ph * 0.2f, x + sz * 0.8f, y + ph * 0.8f, 14, 14, Path.Direction.CW);
                c.save();
                c.clipPath(path);
                atlas.drawBox(c, "face1", x + sz * 0.1f, y + ph * 0.1f, sz * 0.8f, ph * 0.8f, 0f, 1f, spP);
                c.restore();
            }
            c.restore();
        } else {
            float cx = x + sz / 2f, cy = y + sz / 2f, r = sz * 0.5f;
            path.reset();
            path.moveTo(cx, cy - r);
            path.lineTo(cx + r, cy);
            path.lineTo(cx, cy + r);
            path.lineTo(cx - r, cy);
            path.close();
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF3A1E6A);
            c.drawPath(path, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(5f);
            p.setColor(0xFFFF70E0);
            c.drawPath(path, p);
            p.setStyle(Paint.Style.FILL);
            txt(c, "S", cx, cy + r * 0.3f, r * 1.0f, 0xFFFFD0F8, Paint.Align.CENTER);
        }
    }

    private void drawHud(Canvas c) {
        float m = 210f;
        float bw = viewW / 2f - m - 80f;
        portrait(c, p1, true, 40f, 12f, 150f);
        portrait(c, p2, false, viewW - 190f, 12f, 150f);
        bar(c, m, 46, bw, 34, p1.hp / 1000f, disp1 / 1000f, true, hpColor(p1.hp / 1000f), 0xFF301020);
        bar(c, viewW - m - bw, 46, bw, 34, p2.hp / 1000f, disp2 / 1000f, false, hpColor(p2.hp / 1000f), 0xFF301020);
        txt(c, p1.name, m, 38, 30, 0xFFFFFFFF, Paint.Align.LEFT);
        txt(c, p2.name, viewW - m, 38, 30, 0xFFFFFFFF, Paint.Align.RIGHT);
        float mw = bw * 0.7f;
        bar(c, m, 90, mw, 14, p1.meter / 100f, p1.meter / 100f, true, p1.meter >= 100f ? 0xFFFF70F0 : 0xFF40B8FF, 0xFF101830);
        bar(c, viewW - m - mw, 90, mw, 14, p2.meter / 100f, p2.meter / 100f, false, p2.meter >= 100f ? 0xFFFF70F0 : 0xFF40B8FF, 0xFF101830);
        if (atlas.has("uiInf")) {
            float iw = 78f, ih = iw * atlas.h("uiInf") / atlas.w("uiInf");
            spP.setAlpha(p1.meter >= 100f ? 255 : 110);
            atlas.drawBox(c, "uiInf", m + mw + 4f, 97f - ih / 2f, iw, ih, 0f, 1f, spP);
            spP.setAlpha(p2.meter >= 100f ? 255 : 110);
            atlas.drawBox(c, "uiInf", viewW - m - mw - 4f - iw, 97f - ih / 2f, iw, ih, 0f, 1f, spP);
            spP.setAlpha(255);
        }
        if (p1.meter >= 100f && (frame / 10) % 2 == 0) txt(c, "D: ULTIMATE", m + mw + 100f, 104, 22, 0xFFFF90F0, Paint.Align.LEFT);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 2; i++) {
            p.setColor(wins[0] > i ? 0xFFFFD060 : 0x55FFFFFF);
            c.drawCircle(m + 14 + i * 34, 126, 11, p);
            p.setColor(wins[1] > i ? 0xFFFFD060 : 0x55FFFFFF);
            c.drawCircle(viewW - m - 14 - i * 34, 126, 11, p);
        }
        int sec = Math.max(0, (timer + 59) / 60);
        p.setColor(0xCC000000);
        c.drawCircle(viewW / 2f, 66, 42, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4f);
        p.setColor(0xFFFF4060);
        c.drawCircle(viewW / 2f, 66, 42, p);
        p.setStyle(Paint.Style.FILL);
        txt(c, String.valueOf(sec), viewW / 2f, 84, 52, sec <= 10 ? 0xFFFF6070 : 0xFFFFFFFF, Paint.Align.CENTER);
        // tanda BURST saat bar penuh
        int[] bt = {burst0, burst1};
        for (int i = 0; i < 2; i++) {
            if (bt[i] > 0 && atlas.has("uiBurst")) {
                float k = Math.min(1f, bt[i] / 20f);
                float bw2 = 260f, bh2 = bw2 * atlas.h("uiBurst") / atlas.w("uiBurst");
                float bx = i == 0 ? m : viewW - m - bw2;
                spP.setAlpha((int) (255 * k));
                atlas.drawBox(c, "uiBurst", bx, 150f, bw2, bh2, 0f, 1f, spP);
                spP.setAlpha(255);
            }
        }
        // kombo
        if (comboT > 0 && comboN >= 2) {
            float x = comboSide == 0 ? 70f : viewW - 70f - 200f;
            Paint.Align al = Paint.Align.CENTER;
            float cx2 = x + 100f;
            if (atlas.has("uiCombo")) {
                float cw = 200f, chh = cw * atlas.h("uiCombo") / atlas.w("uiCombo");
                spP.setAlpha(255);
                atlas.drawBox(c, "uiCombo", x, 250f, cw, chh * 0.30f, 0f, 0.30f, spP);
                atlas.drawBox(c, "uiCombo", x, 250f + chh * 0.30f + 70f, cw, chh * 0.24f, 0.76f, 1f, spP);
            } else {
                txt(c, "COMBO", cx2, 280, 40, 0xFFFFFFFF, al);
            }
            txt(c, String.valueOf(comboN), cx2, 405, 120, 0xFFFF2A3A, al);
            txt(c, "DAMAGE " + (int) comboDmg, cx2, 520, 28, 0xFFFFFFFF, al);
        }
        button(c, "II", viewW - 60f, 190f, 80f, 54f, 20, false);
        if (phase == INTRO) {
            if (phaseT < 100) {
                float k = Math.min(1f, phaseT / 12f);
                txt(c, "ROUND " + round, viewW / 2f, 400, 110 * (2f - k), 0xFFFFFFFF, Paint.Align.CENTER);
            } else {
                float k = Math.min(1f, (phaseT - 100) / 6f);
                txt(c, "FIGHT!", viewW / 2f, 410, 150 * (1.6f - 0.6f * k), 0xFFFF5068, Paint.Align.CENTER);
            }
        } else if (phase == KOWAIT) {
            if (winner >= 0) txt(c, "K.O.", viewW / 2f, 410, 190, 0xFFFF3040, Paint.Align.CENTER);
            else txt(c, "SERI", viewW / 2f, 410, 150, 0xFFFFFFFF, Paint.Align.CENTER);
        } else if (phase == MATCHEND) {
            boolean won = wins[0] >= 2;
            String ch = won ? "chibi" : "uiChibi";
            if (atlas.has(ch)) {
                float hh = 300f, ww = hh * atlas.w(ch) / atlas.h(ch);
                spP.setAlpha(255);
                atlas.drawBox(c, ch, viewW / 2f - 520f - ww / 2f, 330f, ww, hh, 0f, 1f, spP);
            }
            txt(c, won ? "KAMU MENANG!" : "KAMU KALAH", viewW / 2f, 360, 120, won ? 0xFFFFE070 : 0xFFFF6070, Paint.Align.CENTER);
            txt(c, (wins[0] >= 2 ? p1.name : p2.name) + " menguasai malam", viewW / 2f, 415, 36, 0xFFFFFFFF, Paint.Align.CENTER);
            if (phaseT > 40) {
                button(c, "MAIN LAGI", viewW / 2f - 190f, 520, 330, 78, 23, true);
                button(c, "GANTI KARAKTER", viewW / 2f + 190f, 520, 330, 78, 24, false);
                button(c, "MENU UTAMA", viewW / 2f, 620, 330, 78, 25, false);
            }
        }
        if (paused) {
            p.setColor(0xCC000000);
            c.drawRect(-200, 0, viewW + 200, VH, p);
            if (atlas.has("chibi")) {
                float hh = 280f, ww = hh * atlas.w("chibi") / atlas.h("chibi");
                spP.setAlpha(255);
                atlas.drawBox(c, "chibi", viewW / 2f - 420f - ww / 2f, 250f, ww, hh, 0f, 1f, spP);
            }
            txt(c, "JEDA", viewW / 2f, 330, 120, 0xFFFFFFFF, Paint.Align.CENTER);
            nextBtns.clear();
            button(c, "LANJUT", viewW / 2f, 440, 360, 82, 21, true);
            button(c, "MENU UTAMA", viewW / 2f, 550, 360, 82, 22, false);
        }
    }
    private void drawTitle(Canvas c) {
        float cx = viewW / 2f;
        tp.setTextSize(170);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setStyle(Paint.Style.STROKE);
        tp.setStrokeWidth(18f);
        tp.setColor(0xFF200010);
        c.drawText("LUNAR CLASH", cx, 270, tp);
        tp.setStyle(Paint.Style.FILL);
        tp.setShader(new LinearGradient(0, 130, 0, 280, 0xFFFFFFFF, 0xFFFF5070, Shader.TileMode.CLAMP));
        c.drawText("LUNAR CLASH", cx, 270, tp);
        tp.setShader(null);
        txt(c, "Duel di bawah bulan merah", cx, 330, 38, 0xFFFFC0D0, Paint.Align.CENTER);
        button(c, "LAWAN CPU", cx, 520, 380, 84, 1, true);
        String[] dn = {"MUDAH", "NORMAL", "SULIT"};
        button(c, "KESULITAN: " + dn[diff], cx - 215f, 630, 400, 70, 2, false);
        button(c, "SUARA: " + (soundOn ? "NYALA" : "MATI"), cx + 215f, 630, 400, 70, 3, false);
        if (atlas.has("emblem")) {
            float hh = 340f, ww = hh * atlas.w("emblem") / atlas.h("emblem");
            spP.setAlpha(230);
            atlas.drawBox(c, "emblem", cx - 560f - ww / 2f, 400f, ww, hh, 0f, 1f, spP);
            atlas.drawBox(c, "emblem", cx + 560f - ww / 2f, 400f, ww, hh, 0f, 1f, spP);
            spP.setAlpha(255);
        }
        tA.x = cx - 700f;
        tB.x = cx + 700f;
        tA.draw(c, this);
        tB.draw(c, this);
    }
    private void drawSelect(Canvas c) {
        float cx = viewW / 2f;
        txt(c, "PILIH PETARUNG", cx, 100, 76, 0xFFFFFFFF, Paint.Align.CENTER);
        String[][] info = {
                {"REYN VALKYRIE", "Sang Pedang Harapan", "A tebas, B tebasan berat, hit lanjut A", "C gelombang sabit, D tusukan bulan"},
                {"SERAPHINE", "Penyihir sabit cahaya", "A ketukan sabit, B sapuan lebar", "C bola sihir, D sinar bulan"}};
        for (int i = 0; i < 2; i++) {
            float x = cx + (i == 0 ? -330f : 330f);
            path.reset();
            path.addRoundRect(x - 290, 150, x + 290, 770, 24, 24, Path.Direction.CW);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xDD140A24);
            c.drawPath(path, p);
            c.save();
            c.clipPath(path);
            if (i == 0 && atlas.has("poster")) {
                float pw = 580f, ph = pw * atlas.h("poster") / atlas.w("poster");
                spP.setAlpha(255);
                atlas.drawBox(c, "poster", x - 290f, 150f, pw, ph, 0f, 1f, spP);
            } else if (i == 1) {
                Fighter pv = tB;
                pv.x = x;
                pv.y = 640f;
                pv.face = -1;
                c.save();
                c.scale(1.15f, 1.15f, x, 640f);
                pv.draw(c, this);
                c.restore();
                pv.y = Fighter.GROUND;
            }
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 590, 0, 770, 0x00000000, 0xEE000000, Shader.TileMode.CLAMP));
            c.drawRect(x - 290, 590, x + 290, 770, p);
            p.setShader(null);
            c.restore();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(4f);
            p.setColor(0xFFFF4060);
            c.drawPath(path, p);
            p.setStyle(Paint.Style.FILL);
            txt(c, info[i][0], x, 664, 46, 0xFFFFE070, Paint.Align.CENTER);
            txt(c, info[i][1], x, 696, 26, 0xFFFFFFFF, Paint.Align.CENTER);
            txt(c, info[i][2], x, 728, 22, 0xFFFFC0D0, Paint.Align.CENTER);
            txt(c, info[i][3], x, 756, 22, 0xFFFFC0D0, Paint.Align.CENTER);
            Btn b = new Btn();
            b.x = x - 290;
            b.y = 150;
            b.w = 580;
            b.h = 620;
            b.id = 10 + i;
            nextBtns.add(b);
        }
        txt(c, "Ketuk kartu untuk bertarung   |   ketuk ◄ ► dua kali = lari", cx, 850, 28, 0xFFFFFFFF, Paint.Align.CENTER);
    }
    private void drawControls(Canvas c) {
        float[] k = ctl();
        String[] lb = {"◄", "►", "▲", "A", "B", "C", "D", "▼"};
        int[] colr = {0xFFB0B8E0, 0xFFB0B8E0, 0xFFB0B8E0, 0xFF80E0FF, 0xFFFFC060, 0xFFFF80E0, 0xFFFF5060, 0xFFB0B8E0};
        int h = held;
        for (int i = 0; i < 8; i++) {
            boolean on = (h & (1 << i)) != 0;
            p.setStyle(Paint.Style.FILL);
            p.setColor(on ? 0x88FFFFFF : 0x33000000);
            c.drawCircle(k[i * 3], k[i * 3 + 1], k[i * 3 + 2], p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(4f);
            p.setColor((colr[i] & 0x00FFFFFF) | 0xAA000000);
            c.drawCircle(k[i * 3], k[i * 3 + 1], k[i * 3 + 2], p);
            p.setStyle(Paint.Style.FILL);
            tp.setTextSize(k[i * 3 + 2] * 0.9f);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setStyle(Paint.Style.FILL);
            tp.setColor((colr[i] & 0x00FFFFFF) | 0xCC000000);
            c.drawText(lb[i], k[i * 3], k[i * 3 + 1] + k[i * 3 + 2] * 0.32f, tp);
        }
    }
}
