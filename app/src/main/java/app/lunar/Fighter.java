package app.lunar;

import android.graphics.Canvas;
import android.graphics.LightingColorFilter;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;

/** Petarung: logika gerak, serangan, dan gambar tubuh. */
final class Fighter {
    static final int IDLE = 0, WALK = 1, JUMP = 2, ATK = 3, HIT = 4, BLOCK = 5, KO = 6, WIN = 7, DASH = 8, CROUCH = 9;
    static final float GROUND = 760f;

    final int id; // 0 Kaien, 1 Seraphine
    final String name;
    final Move[] mvs = new Move[5]; // A, B, C, D, udara
    float x, y = GROUND, vx, vy;
    int face = 1;
    float hp = 1000f, meter = 0f;
    int state = IDLE, t, stun;
    Move mv;
    boolean hitDone, connected;
    int chain, combo, comboTimer;
    boolean l, r, u, d;
    int dashDir;
    boolean blockLow;
    String set = "la";
    int bufA, bufB, bufC, bufD;
    Fighter opp;
    float time;
    final float[] trail = new float[8 * 4];
    int trailN;
    float flashT;

    Fighter(int id) {
        this.id = id;
        if (id == 0) {
            name = "KAIEN";
            mvs[0] = Move.m(5, 3, 9, 38, 125, 5, 16, 11, 0, 5, -105, 25);
            mvs[1] = Move.m(11, 4, 20, 88, 175, 9, 26, 15, 1, 8, -150, 70);
            mvs[1].lunge = 5f;
            mvs[1].launch = -9f;
            Move c = Move.m(14, 1, 24, 72, 70, 8, 24, 14, 2, 7, -30, 0);
            c.proj = true;
            c.speed = 15f;
            c.size = 34f;
            c.life = 90;
            mvs[2] = c;
            Move d = Move.m(10, 20, 26, 270, 210, 14, 50, 22, 3, 14, -20, 5);
            d.lunge = 30f;
            d.cost = 100f;
            d.launch = -14f;
            mvs[3] = d;
        } else {
            name = "SERAPHINE";
            mvs[0] = Move.m(6, 3, 10, 34, 150, 5, 17, 11, 0, 5, -115, 20);
            mvs[1] = Move.m(16, 5, 24, 92, 235, 9, 28, 16, 1, 9, -160, 80);
            mvs[1].launch = -8f;
            Move c = Move.m(16, 1, 26, 96, 70, 9, 28, 15, 2, 8, -20, -5);
            c.proj = true;
            c.speed = 8.5f;
            c.size = 50f;
            c.life = 130;
            mvs[2] = c;
            Move d = Move.m(22, 34, 30, 255, 1000, 12, 55, 24, 3, 16, -10, -10);
            d.beam = true;
            d.cost = 100f;
            d.launch = -10f;
            d.hy0 = -250;
            d.hy1 = 0;
            mvs[3] = d;
        }
        Move a = Move.m(5, 6, 10, 42, 110, 4, 18, 12, 0, 5, -40, 70);
        a.hy0 = -140;
        a.hy1 = 30;
        a.air = true;
        mvs[4] = a;
    }

    void reset(float px, int f) {
        x = px;
        y = GROUND;
        vx = 0;
        vy = 0;
        face = f;
        hp = 1000f;
        state = IDLE;
        t = 0;
        stun = 0;
        mv = null;
        combo = 0;
        comboTimer = 0;
        bufA = bufB = bufC = bufD = 0;
        trailN = 0;
        flashT = 0;
    }

    boolean grounded() {
        return y >= GROUND - 0.5f && vy >= 0;
    }

    void pressA() { bufA = 9; }
    void pressB() { bufB = 9; }
    void pressC() { bufC = 9; }
    void pressD() { bufD = 9; }

    boolean free() {
        return state == IDLE || state == WALK || state == JUMP || state == CROUCH;
    }

    float hurtH() {
        return state == CROUCH || (state == BLOCK && blockLow) ? 100f : 215f;
    }

    void dash(int sign, GameView g) {
        if (!(state == IDLE || state == WALK || state == CROUCH) || !grounded()) return;
        state = DASH;
        t = 0;
        dashDir = sign;
        g.snd.play(Snd.JUMP);
    }

    boolean holdingBack(Fighter att) {
        return x > att.x ? r : l;
    }

    void start(Move m, GameView g) {
        mv = m;
        state = ATK;
        t = 0;
        if (m == mvs[0]) set = "la";
        else if (m == mvs[1]) set = "he";
        else if (m == mvs[2]) set = "sp";
        else if (m == mvs[3]) set = "ul";
        else set = "me";
        hitDone = false;
        connected = false;
        if (m.cost > 0) {
            meter -= m.cost;
            g.snd.play(Snd.ULT);
            g.flash(0.5f, 0xFFFFFFFF);
            g.hitstop = Math.max(g.hitstop, 18);
        } else {
            g.snd.play(m.rank >= 1 ? Snd.SWING2 : Snd.SWING);
        }
        if (m.rank == 0 && !m.air) vx = 0;
        else if (!m.air && m.lunge == 0) vx *= 0.3f;
    }

    private boolean tryAttack(GameView g, boolean cancel) {
        boolean ground = grounded();
        int minRank = cancel ? mv.rank : 0;
        if (bufD > 0 && ground && meter >= 100f && (!cancel || mv.rank < 3)) {
            bufD = 0;
            start(mvs[3], g);
            return true;
        }
        if (bufC > 0 && 2 >= minRank && (ground || !cancel)) {
            bufC = 0;
            if (!ground) return false;
            start(mvs[2], g);
            return true;
        }
        if (bufB > 0 && 1 >= minRank) {
            bufB = 0;
            start(ground ? mvs[1] : mvs[4], g);
            chain = cancel ? chain + 1 : 0;
            return true;
        }
        if (bufA > 0 && 0 >= minRank && (!cancel || chain < 3)) {
            bufA = 0;
            start(ground ? mvs[0] : mvs[4], g);
            chain = cancel ? chain + 1 : 0;
            if (ground && cancel) set = "me";
            return true;
        }
        return false;
    }

    void update(GameView g) {
        time += 1f;
        if (bufA > 0) bufA--;
        if (bufB > 0) bufB--;
        if (bufC > 0) bufC--;
        if (bufD > 0) bufD--;
        if (flashT > 0) flashT--;
        t++;
        if (comboTimer > 0) {
            comboTimer--;
            if (comboTimer == 0) combo = 0;
        }
        // fisika
        boolean wasAir = !grounded();
        if (y < GROUND || vy < 0) {
            vy += 0.95f;
            y += vy;
            if (y >= GROUND) {
                y = GROUND;
                vy = 0;
                if (wasAir) g.landed(this);
            }
        }
        x += vx;
        float lo = g.stageL, hi = g.stageR;
        if (x < lo) {
            x = lo;
            vx = 0;
        }
        if (x > hi) {
            x = hi;
            vx = 0;
        }
        if (state == KO) {
            if (grounded()) vx *= 0.93f;
            return;
        }
        if (state == WIN) {
            vx *= 0.8f;
            return;
        }
        if (state == HIT) {
            if (grounded()) vx *= 0.9f;
            stun--;
            if (stun <= 0 && grounded()) {
                state = IDLE;
                t = 0;
                comboTimer = 1;
            }
            return;
        }
        if (state == BLOCK) {
            vx *= 0.88f;
            stun--;
            if (stun <= 0) {
                state = IDLE;
                t = 0;
            }
            return;
        }
        if (state == DASH) {
            if (t < 12) vx = dashDir * 15f;
            else vx *= 0.7f;
            if (t >= 15) {
                state = IDLE;
                t = 0;
            }
            if (t > 6 && tryAttack(g, false)) return;
            return;
        }
        if (state == ATK) {
            updateAttack(g);
            return;
        }
        // bebas bergerak
        if (grounded()) face = opp.x >= x ? 1 : -1;
        float spd = id == 0 ? 6.2f : 5.4f;
        if (tryAttack(g, false)) return;
        if (grounded()) {
            if (u) {
                vy = -22.5f;
                vx = (r ? 1 : 0) * spd * 0.95f - (l ? 1 : 0) * spd * 0.95f;
                state = JUMP;
                t = 0;
                g.snd.play(Snd.JUMP);
                return;
            }
            if (d && !(l != r && false)) {
                vx *= 0.5f;
                if (state != CROUCH) t = 0;
                state = CROUCH;
                return;
            }
            if (l != r) {
                vx = r ? spd : -spd;
                if (state != WALK) t = 0;
                state = WALK;
            } else {
                vx *= 0.6f;
                if (state != IDLE) t = 0;
                state = IDLE;
            }
        } else {
            state = JUMP;
        }
    }

    private void updateAttack(GameView g) {
        Move m = mv;
        int su = m.startup, ac = m.active, rec = m.recovery;
        int total = su + ac + rec;
        boolean inActive = t >= su && t < su + ac;
        if (m.lunge != 0f) {
            if (t >= su - 2 && t < su + ac) vx = face * m.lunge;
            else vx *= 0.7f;
        } else if (m.air) {
            // diam di udara, jatuh biasa
        } else {
            vx *= 0.8f;
        }
        if (t == su) {
            if (m.proj) {
                g.spawnProj(this, m);
            }
            if (!m.proj && !m.beam) g.snd.play(Snd.SWING2);
        }
        if (inActive && !m.proj && !hitDone) {
            if (g.checkMeleeHit(this, opp, m)) {
                hitDone = true;
                connected = true;
            }
        }
        if (m.beam && inActive && t % 6 == 0) g.beamFx(this, m);
        // batalkan jurus setelah mengenai
        if (connected && t >= su && t < su + ac + rec / 2 && state == ATK) {
            if (tryAttack(g, true)) return;
        }
        if (t >= total) {
            state = IDLE;
            t = 0;
            mv = null;
            chain = 0;
        } else if (m.air && grounded() && t > 2) {
            // mendarat saat serangan udara: pemulihan singkat
            if (t < su + ac) t = su + ac;
        }
    }

    // ===== AI sederhana mengisi input =====
    int aiT, aiMode;

    void ai(GameView g, int diff) {
        l = r = u = d = false;
        float dx = opp.x - x;
        float d = Math.abs(dx);
        int toward = dx > 0 ? 1 : -1;
        float rate = diff == 0 ? 0.035f : diff == 1 ? 0.06f : 0.11f;
        if (state == HIT || state == KO || state == WIN) return;
        aiT--;
        if (aiT <= 0) {
            aiT = 8 + g.rnd.nextInt(diff == 2 ? 10 : 24);
            float rr = g.rnd.nextFloat();
            if (d > 520) aiMode = rr < 0.18f ? 3 : 1;
            else if (d > 250) aiMode = rr < 0.5f ? 1 : (rr < 0.7f ? 2 : (rr < 0.85f ? 4 : 0));
            else aiMode = rr < 0.55f ? 2 : (rr < 0.7f ? 5 : (rr < 0.85f ? 0 : 6));
        }
        boolean oppAtk = opp.state == ATK && opp.t < opp.mv.startup + opp.mv.active;
        switch (aiMode) {
            case 1:
                if (toward > 0) r = true;
                else l = true;
                if (d > 420 && grounded() && g.rnd.nextFloat() < 0.012f) dash(toward, g);
                break;
            case 3:
                if (grounded() && g.rnd.nextFloat() < 0.5f) pressC();
                aiMode = 1;
                break;
            case 4:
                if (grounded() && g.rnd.nextFloat() < rate * 4f) u = true;
                if (toward > 0) r = true;
                else l = true;
                break;
            case 5:
                if (toward > 0) l = true;
                else r = true;
                break;
            case 6:
                break;
            case 2:
                if (d > 150 + (id == 1 ? 40 : 0)) {
                    if (toward > 0) r = true;
                    else l = true;
                }
                break;
            default:
                break;
        }
        if (oppAtk && d < 330 && g.rnd.nextFloat() < (diff == 0 ? 0.25f : diff == 1 ? 0.5f : 0.75f)) {
            if (toward > 0) l = true;
            else r = true;
            l = toward > 0;
            r = toward < 0;
        }
        if (state == ATK) {
            if (connected && g.rnd.nextFloat() < (diff == 0 ? 0.1f : 0.3f)) {
                if (g.rnd.nextFloat() < 0.5f) pressB();
                else pressA();
                if (g.rnd.nextFloat() < 0.25f) pressC();
            }
            return;
        }
        float reach = id == 0 ? 150f : 190f;
        if (d < reach && free() && g.rnd.nextFloat() < rate * 3f) {
            float q = g.rnd.nextFloat();
            if (meter >= 100 && q < 0.4f) pressD();
            else if (q < 0.5f) pressA();
            else pressB();
        }
        if (meter >= 100f && d < 330 && g.rnd.nextFloat() < rate * 0.8f) pressD();
        if (id == 1 && meter >= 100f && d > 330 && g.rnd.nextFloat() < rate) pressD();
    }

    // ===== gambar =====
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    private static float lerp(float a, float b, float k) {
        return a + (b - a) * Math.max(0f, Math.min(1f, k));
    }

    private float weaponAngle(float base) {
        if (state != ATK || mv == null || mv.proj && t > mv.startup + 8) return base;
        Move m = mv;
        int su = m.startup, ac = m.active;
        if (t < su) {
            float k = t / (float) su;
            return lerp(base, m.a0, k * k);
        }
        if (t < su + ac) return lerp(m.a0, m.a1, (t - su) / (float) Math.max(1, ac - 1));
        float k = (t - su - ac) / (float) Math.max(1, m.recovery);
        return lerp(m.a1, base, k);
    }

    void draw(Canvas c, GameView g) {
        if (id == 0 && g.atlas.ok) {
            drawSprite(c, g);
            return;
        }
        float bob = state == IDLE ? (float) Math.sin(time * 0.09f) * 4f : 0f;
        float lean = 0f, legSp = 22f, lift = 0f, base = -55f;
        if (state == WALK) {
            legSp = (float) Math.sin(time * 0.32f) * 30f;
            base = -45f;
            lean = 6f * face * (vx * face > 0 ? 1 : -1) * face;
            lean = 5f;
        } else if (state == DASH) {
            legSp = 30f;
            base = -30f;
            lean = 22f;
        } else if (state == JUMP) {
            legSp = 16f;
            lift = 34f;
            base = -75f;
        } else if (state == HIT) {
            lean = -18f;
            base = 70f;
        } else if (state == BLOCK) {
            lean = -6f;
            base = -95f;
        } else if (state == WIN) {
            base = -100f;
        }
        float wa = weaponAngle(base);
        boolean atkActive = state == ATK && mv != null;
        if (atkActive) {
            float prog = t < mv.startup ? -((mv.startup - t) / (float) mv.startup) : 1f;
            lean = prog < 0 ? -10f * (-prog) : 16f;
            if (mv.lunge != 0f) lean = 22f;
        }
        // jejak tebasan
        float hx = 0, hy = 0, tx = 0, ty = 0;
        c.save();
        c.translate(x, y);
        float rot = 0f;
        if (state == KO) {
            rot = Math.min(84f, t * 6f);
            c.rotate(-rot * face, 0, 0);
            if (!grounded()) c.translate(0, 0);
        }
        c.scale(face, state == CROUCH ? 0.76f : 1f);
        // bayangan
        c.save();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x55000000);
        float sh = Math.max(0.4f, 1f - (GROUND - y) / 400f);
        c.restore();

        int pants = id == 0 ? 0xFF1A1830 : 0xFF2A1840;
        int skin = 0xFFF0D2BC;
        float hipx = 0, hipy = -100f + bob;
        float shx = lean, shy = -172f + bob * 0.6f;
        float headx = lean * 1.2f + 5f, heady = -206f + bob;
        // belakang: rambut / jubah
        float sway = (float) Math.sin(time * 0.1f) * 6f - vx * face * 2.5f;
        if (id == 0) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF7A0E1E);
            path.reset();
            path.moveTo(shx - 6, shy + 6);
            path.lineTo(shx + 10, shy + 4);
            path.lineTo(hipx - 30 - sway, hipy + 62 + bob);
            path.lineTo(hipx - 8, hipy + 70 + bob);
            path.lineTo(hipx - 50 - sway * 1.4f, hipy + 40);
            path.close();
            c.drawPath(path, p);
        } else {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF6A2FB0);
            path.reset();
            path.moveTo(headx - 14, heady - 14);
            path.lineTo(headx + 6, heady - 10);
            path.lineTo(hipx - 40 - sway * 1.6f, hipy + 40);
            path.lineTo(hipx - 62 - sway * 2f, hipy - 10);
            path.lineTo(headx - 34, heady + 10);
            path.close();
            c.drawPath(path, p);
        }
        // kaki
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(17f);
        p.setColor(pants);
        for (int i = 0; i < 2; i++) {
            float fx = i == 0 ? legSp : -legSp;
            float fy = -(i == 0 ? lift : lift * 0.4f);
            float kx = (hipx + fx) / 2f + 12f, ky = (hipy + fy) / 2f - 4f;
            path.reset();
            path.moveTo(hipx, hipy);
            path.quadTo(kx, ky, fx, fy - 4);
            c.drawPath(path, p);
            p.setColor(0xFF111018);
            p.setStrokeWidth(15f);
            c.drawLine(fx, fy - 4, fx + 14, fy - 4, p);
            p.setStrokeWidth(17f);
            p.setColor(pants);
        }
        // badan
        int body = id == 0 ? 0xFF1C2038 : 0xFF3A1E6A;
        p.setColor(body);
        p.setStrokeWidth(36f);
        c.drawLine(hipx, hipy - 4, shx, shy + 18, p);
        if (id == 1) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF4C2A8A);
            path.reset();
            path.moveTo(hipx - 18, hipy - 14);
            path.lineTo(hipx + 18, hipy - 14);
            path.lineTo(hipx + 52 + sway * 0.3f, hipy + 56);
            path.lineTo(hipx - 52 + sway * 0.3f, hipy + 56);
            path.close();
            c.drawPath(path, p);
            p.setColor(0xFFE8B8FF);
            c.drawRect(hipx - 18, hipy - 20, hipx + 18, hipy - 12, p);
            p.setStyle(Paint.Style.STROKE);
        } else {
            p.setStrokeWidth(8f);
            p.setColor(0xFFC8203A);
            c.drawLine(shx - 10, shy + 14, hipx + 10, hipy - 6, p);
            p.setStrokeWidth(10f);
            p.setColor(0xFF0A0A12);
            c.drawLine(hipx - 16, hipy - 8, hipx + 16, hipy - 8, p);
        }
        // leher dan kepala
        p.setStrokeWidth(12f);
        p.setColor(skin);
        c.drawLine(shx, shy + 6, headx - 2, heady + 14, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(skin);
        c.drawCircle(headx, heady, 24f, p);
        // rambut
        if (id == 0) {
            p.setColor(0xFFE8ECF8);
            path.reset();
            path.moveTo(headx - 26, heady + 4);
            path.lineTo(headx - 30 - sway, heady - 26);
            path.lineTo(headx - 14, heady - 18);
            path.lineTo(headx - 14 - sway * 0.5f, heady - 44);
            path.lineTo(headx + 2, heady - 26);
            path.lineTo(headx + 12, heady - 46);
            path.lineTo(headx + 18, heady - 22);
            path.lineTo(headx + 28, heady - 30);
            path.lineTo(headx + 26, heady - 6);
            path.lineTo(headx + 12, heady - 12);
            path.lineTo(headx - 6, heady - 4);
            path.close();
            c.drawPath(path, p);
            p.setColor(0xFFFF3050);
        } else {
            p.setColor(0xFF9A55E0);
            path.reset();
            path.moveTo(headx - 26, heady + 8);
            path.quadTo(headx - 28, heady - 40, headx + 6, heady - 34);
            path.quadTo(headx + 30, heady - 32, headx + 27, heady - 8);
            path.lineTo(headx + 12, heady - 14);
            path.quadTo(headx - 2, heady - 6, headx - 10, heady - 14);
            path.close();
            c.drawPath(path, p);
            p.setColor(0xFFFFE070);
            c.drawCircle(headx - 6, heady - 36, 5f, p);
            p.setColor(0xFFFF60D0);
        }
        // mata
        float eyeY = heady + (state == HIT ? 4 : 0);
        c.drawRect(headx + 6, eyeY - 2, headx + 20, eyeY + 4, p);
        if (state == HIT || state == KO) {
            p.setColor(0xFF201020);
            c.drawRect(headx + 6, eyeY - 2, headx + 20, eyeY + 1, p);
        }
        // lengan dan senjata
        float ang = (float) Math.toRadians(wa);
        float hxx = shx + 52f * (float) Math.cos(ang);
        float hyy = shy + 52f * (float) Math.sin(ang);
        hx = hxx;
        hy = hyy;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(15f);
        p.setColor(body);
        c.drawLine(shx, shy + 4, (shx + hxx) / 2f, (shy + hyy) / 2f + 10f, p);
        c.drawLine((shx + hxx) / 2f, (shy + hyy) / 2f + 10f, hxx, hyy, p);
        p.setColor(skin);
        p.setStrokeWidth(12f);
        c.drawCircle(hxx, hyy, 7f, p);
        float dx = (float) Math.cos(ang), dy = (float) Math.sin(ang);
        float len = id == 0 ? 150f : 175f;
        tx = hxx + dx * len;
        ty = hyy + dy * len;
        if (id == 0) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(0x4466E8FF);
            p.setStrokeWidth(26f);
            c.drawLine(hxx + dx * 20, hyy + dy * 20, tx, ty, p);
            p.setColor(0xFFA8F0FF);
            p.setStrokeWidth(11f);
            c.drawLine(hxx + dx * 14, hyy + dy * 14, tx, ty, p);
            p.setColor(0xFFFFFFFF);
            p.setStrokeWidth(4f);
            c.drawLine(hxx + dx * 14, hyy + dy * 14, tx, ty, p);
            p.setColor(0xFF2A1810);
            p.setStrokeWidth(9f);
            c.drawLine(hxx - dx * 20, hyy - dy * 20, hxx + dx * 14, hyy + dy * 14, p);
            p.setColor(0xFFD0A030);
            p.setStrokeWidth(6f);
            float px = -dy, py = dx;
            c.drawLine(hxx + dx * 14 - px * 14, hyy + dy * 14 - py * 14, hxx + dx * 14 + px * 14, hyy + dy * 14 + py * 14, p);
        } else {
            float bx = hxx - dx * 40, by = hyy - dy * 40;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(0xFF3A2250);
            p.setStrokeWidth(9f);
            c.drawLine(bx, by, tx, ty, p);
            float px = -dy, py = dx;
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x55FF60D0);
            path.reset();
            path.moveTo(tx - dx * 20, ty - dy * 20);
            path.quadTo(tx + dx * 40 + px * 95, ty + dy * 40 + py * 95, tx + dx * 85 + px * 25, ty + dy * 85 + py * 25);
            path.quadTo(tx + dx * 20 + px * 58, ty + dy * 20 + py * 58, tx - dx * 20, ty - dy * 20);
            path.close();
            c.drawPath(path, p);
            p.setColor(0xFFFFB0F0);
            c.save();
            c.scale(0.86f, 0.86f, tx, ty);
            c.drawPath(path, p);
            c.restore();
            p.setColor(0xFFFFFFFF);
            c.drawCircle(tx + dx * 8, ty + dy * 8, 6f, p);
        }
        // kilap saat terkena
        if (flashT > 0 && ((int) flashT & 2) == 0) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x55FFFFFF);
            c.drawRect(-60, -250, 60, 6, p);
        }
        c.restore();
        // jejak tebasan di ruang dunia
        boolean slashing = state == ATK && mv != null && !mv.proj && !mv.beam && t >= mv.startup - 2 && t < mv.startup + mv.active + 6;
        if (slashing) {
            if (trailN >= 8) {
                System.arraycopy(trail, 4, trail, 0, 28);
                trailN = 7;
            }
            int o = trailN * 4;
            trail[o] = x + face * hx;
            trail[o + 1] = y + hy;
            trail[o + 2] = x + face * tx;
            trail[o + 3] = y + ty;
            trailN++;
        } else if (trailN > 0 && (int) time % 2 == 0) {
            System.arraycopy(trail, 4, trail, 0, (trailN - 1) * 4);
            trailN--;
        }
        if (trailN >= 2) {
            p.setStyle(Paint.Style.FILL);
            for (int i = 1; i < trailN; i++) {
                int a = (int) (190f * i / trailN);
                int col = id == 0 ? 0x66E8FF : 0xFF70E0;
                p.setColor((a << 24) | col);
                path.reset();
                path.moveTo(trail[(i - 1) * 4], trail[(i - 1) * 4 + 1]);
                path.lineTo(trail[(i - 1) * 4 + 2], trail[(i - 1) * 4 + 3]);
                path.lineTo(trail[i * 4 + 2], trail[i * 4 + 3]);
                path.lineTo(trail[i * 4], trail[i * 4 + 1]);
                path.close();
                c.drawPath(path, p);
            }
        }
    }

    private Paint spP, addP, flashP;
    private static final String[] LA = {"la0", "la1", "la2", "la3", "la4"};
    private static final String[] ME = {"me0", "me1", "me2", "me3", "me4"};
    private static final String[] HE = {"he0", "he1", "he2", "he3"};
    private static final String[] SP = {"sp0", "sp1", "sp2", "sp3"};
    private static final String[] UL = {"ul0", "ul1", "ul1", "ul3"};

    private String frameName() {
        switch (state) {
            case IDLE:
                return "idle" + ((int) (time / 7f) % 6);
            case WALK:
                return "walk" + ((int) (time / 5f) % 6);
            case CROUCH:
                return "crouch" + Math.min(2, t / 3);
            case JUMP:
                if (vy < -13f) return "jump0";
                if (vy < -4f) return "jump1";
                if (vy < 4f) return "jump2";
                if (vy < 12f) return "jump3";
                return "jump4";
            case DASH:
                return dashDir == face ? "dash" + Math.min(3, t / 3) : "block1";
            case BLOCK:
                return blockLow ? "crouch" + (2 + Math.min(2, t / 4)) : "block" + Math.min(2, t / 3);
            case HIT:
                if (!grounded()) return "ht3";
                if (t < 4) return "ht0";
                if (t < 9) return "ht1";
                if (t < 16) return "ht2";
                return "ht4";
            case KO:
                if (!grounded()) return "ht3";
                return "kd0";
            case WIN:
                return t < 24 ? "vi0" : (t < 48 ? "vi1" : "vi2");
            case ATK: {
                String[] seq = "me".equals(set) ? ME : "he".equals(set) ? HE : "sp".equals(set) ? SP : "ul".equals(set) ? UL : LA;
                if (mv != null && mv.air) {
                    return t < mv.startup ? "me1" : "me3";
                }
                int total = mv.startup + mv.active + mv.recovery;
                int idx = Math.min(seq.length - 1, (int) (t / (float) total * seq.length));
                return seq[idx];
            }
            default:
                return "idle0";
        }
    }

    private void drawSprite(Canvas c, GameView g) {
        Atlas a = g.atlas;
        if (spP == null) {
            spP = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            addP = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            addP.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
            flashP = new Paint(spP);
            flashP.setColorFilter(new LightingColorFilter(0xFFFFFF, 0x707070));
        }
        boolean flip = face < 0;
        float S = 1.2f;
        if (meter >= 100f && (state == IDLE || state == WALK || state == CROUCH || state == BLOCK)) {
            float k = 0.9f + 0.1f * (float) Math.sin(time * 0.2f);
            addP.setAlpha(150);
            a.draw(c, "fxAura1", x, y + 14f, 0.62f * k, 0.62f * k, flip, addP);
        }
        if (state == ATK && mv != null && mv.cost > 0 && t < mv.startup + 6) {
            float k = Math.min(1f, t / 10f);
            addP.setAlpha(210);
            a.drawCenter(c, "fxCircle", x, y - 4f, 0.9f * k, 0.26f * k, false, addP);
            a.draw(c, "fxAura2", x, y + 10f, 0.7f * k, 0.7f * k, flip, addP);
        }
        Paint pp = (flashT > 0 && ((int) flashT & 2) == 0) ? flashP : spP;
        a.draw(c, frameName(), x, y, S, S, flip, pp);
    }

    void shadow(Canvas c) {
        float k = Math.max(0.35f, 1f - (GROUND - y) / 420f);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x66000000);
        c.drawOval(x - 60 * k, GROUND - 9, x + 60 * k, GROUND + 9, p);
    }
}
