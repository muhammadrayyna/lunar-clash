package app.lunar;

import java.util.Random;

/**
 * Petarung 2D. Semua jurus berupa timeline frame sprite: kotak serang hanya aktif
 * saat frame serangan tampil, dan jangkauannya dihitung dari ujung sprite frame itu.
 */
final class Fighter {
    static final int IDLE = 0, WALK = 1, JUMP = 2, ATK = 3, HIT = 4, BLOCK = 5, LAUNCH = 6, DOWN = 7, KO = 8, WIN = 9, DASH = 10;
    static final int BL = 1, BR = 2, BU = 4, BA = 8, BB = 16, BC = 32, BD = 64, BDASH = 128, BGUARD = 256, BDN = 512, BJUMP = 1024;
    static final int NB = 11;
    static final float ZMIN = -110f, ZMAX = 90f;
    static final int CD_B = 240, CD_C = 360;
    static final float GROUND = 760f, SW = 1.4f, HIT_SCALE = 0.8f, HALF = 38f, BODY = 270f, GRAV = 1.05f;
    static final int M_A1 = 0, M_A2 = 1, M_A3 = 2, M_B = 3, M_C = 4, M_D = 5, M_AIR = 6;
    static final int MAXHP = 1000;
    static Atlas atlas;
    private static final Random RND = new Random();

    static final class Mv {
        String[] fr;
        int[] du;
        boolean[] act;
        float[] dmg, lunge;
        float hy0, hy1, launch, push;
        int stunHit, stunBlock, hitstop, sfx, projFrame = -1, invTicks;
        boolean air;
        float cost;

        int total() {
            int t = 0;
            for (int d : du) t += d;
            return t;
        }

        int lastAct() {
            int l = -1;
            for (int i = 0; i < act.length; i++) if (act[i]) l = i;
            return l;
        }
    }

    private static Mv mk(String fr, String du, String act, String dmg, String lunge, float hy0, float hy1, float launch, float push,
                         int stunHit, int stunBlock, int hitstop, int sfx) {
        Mv m = new Mv();
        m.fr = fr.split(",");
        String[] d = du.split(","), a = act.split(","), g = dmg.split(","), l = lunge.split(",");
        int n = m.fr.length;
        m.du = new int[n];
        m.act = new boolean[n];
        m.dmg = new float[n];
        m.lunge = new float[n];
        for (int i = 0; i < n; i++) {
            m.du[i] = Integer.parseInt(d[i]);
            m.act[i] = a[i].equals("1");
            m.dmg[i] = Float.parseFloat(g[i]);
            m.lunge[i] = Float.parseFloat(l[i]);
        }
        m.hy0 = hy0;
        m.hy1 = hy1;
        m.launch = launch;
        m.push = push;
        m.stunHit = stunHit;
        m.stunBlock = stunBlock;
        m.hitstop = hitstop;
        m.sfx = sfx;
        return m;
    }

    static final Mv[] MV = new Mv[7];

    static {
        // A1: tusukan lurus (cm2 = tombak lurus ke depan)
        MV[M_A1] = mk("cm11,cm1,cm2,cm0", "3,3,6,7", "0,0,1,0", "0,0,40,0", "0,2,4,0", -215, -70, 0, 5, 20, 13, 5, Snd.SWING);
        // A2: tebasan ke atas (cm3 = tombak naik diagonal)
        MV[M_A2] = mk("cm4,cm3,cm5,cm11", "4,6,6,5", "0,1,0,0", "0,55,0,0", "1,3,0,0", -330, -90, 0, 6, 24, 14, 6, Snd.SWING);
        // A3: hantaman dari atas (cm8-cm9 angkat, cm10 membanting), menjatuhkan lawan
        MV[M_A3] = mk("cm8,cm9,cm10,cm11", "4,5,8,8", "0,0,1,0", "0,0,70,0", "1,1,3,0", -260, -20, -11, 9, 0, 18, 8, Snd.SWING2);
        // B: dua tusukan (cm6 lalu cm7), yang kedua menjatuhkan
        MV[M_B] = mk("cm5,cm6,cm7,cm11", "8,5,6,10", "0,1,1,0", "0,45,70,0", "0,3,3,0", -330, -30, -10, 10, 24, 20, 8, Snd.SWING2);
        // C: gestur melepas tebasan merah (proyektil keluar di frame sk2)
        MV[M_C] = mk("sk1,sk2,sk3", "6,10,9", "0,0,0", "0,0,0", "0,0,0", -200, -100, 0, 0, 0, 0, 0, Snd.PROJ);
        MV[M_C].projFrame = 1;
        // D: ultimate, tiga serangan (sk4, sk5, sk6)
        MV[M_D] = mk("sk0,sk4,sk5,sk6,sk7", "14,5,5,9,12", "0,1,1,1,0", "0,50,60,150,0", "0,9,9,6,0", -330, -20, -14, 12, 30, 24, 10, Snd.ULT);
        MV[M_D].cost = 100;
        MV[M_D].invTicks = 20;
        // Serangan udara (sk9)
        MV[M_AIR] = mk("sk8,sk9", "3,14", "0,1", "0,45", "0,0", -190, 10, -7, 6, 18, 12, 5, Snd.SWING);
        MV[M_AIR].air = true;
    }

    static final String[] IDLE_SEQ = new String[12];
    static final String[] RUN = new String[12];

    static {
        for (int i = 0; i < 12; i++) {
            IDLE_SEQ[i] = "id" + i;
            RUN[i] = "rn" + i;
        }
    }

    final int side;
    Fighter opp;
    float x, y = GROUND, vx, vy, gz;
    int id;
    float maxhp = MAXHP, dmgMul = 1f, sz = 1f;
    boolean human, aggro, boss;
    int cdB, cdC;
    float wvx, wvz, walkPh;
    static final float WALK_F = 5.0f, WALK_B = 3.6f, WALK_Z = 3.3f, STRIDE = 19f;
    final int[] hitTgt = new int[8];
    int face = 1, state = IDLE, mv, tick, anim, stun, flash, inv, dashCool, hitMask, combo, juggle;
    float hp = MAXHP, meter;
    int comboT;
    int wins;
    boolean backDash, spawned, airUsed, ko, guarding, threat, canProj = true, spawnProj, landed;
    int in, prev, landT, airT, guardT, lastF = -1, actStart = -1;
    boolean heavyB;
    float voy;
    final int[] buf = new int[NB];
    final int[] sfx = new int[6];
    int nsfx;
    // visual: squash/stretch, miring, bayangan gerak, transisi antar frame
    float vsx = 1f, vsy = 1f, vrot;
    final float[] tx = new float[8], ty = new float[8], tsx = new float[8], tsy = new float[8], trot = new float[8];
    final int[] tface = new int[8], tAge = new int[8];
    final String[] tFrame = new String[8];
    int tIdx;
    String curFrame, prevFrame;
    int frameT;
    float jit;
    // AI
    private int aiT, aiHold, aiPress, aiPressT;

    Fighter(int side) {
        this.side = side;
    }

    void reset(float px, int f) {
        reset(px, 0f, f);
    }

    float gy() {
        return GROUND + gz;
    }

    private int dirNow() {
        return ((in & BR) != 0 ? 1 : 0) - ((in & BL) != 0 ? 1 : 0);
    }

    private void moveZ(float d) {
        boolean g = ground();
        gz = Math.max(ZMIN, Math.min(ZMAX, gz + d));
        if (g) y = GROUND + gz;
    }

    void reset(float px, float z, int f) {
        x = px;
        gz = z;
        y = GROUND + z;
        cdB = cdC = 0;
        comboT = 0;
        wvx = wvz = walkPh = 0f;
        for (int i = 0; i < 8; i++) hitTgt[i] = 0;
        vx = vy = 0;
        face = f;
        state = IDLE;
        mv = 0;
        tick = anim = stun = flash = inv = dashCool = hitMask = combo = juggle = 0;
        hp = maxhp;
        ko = false;
        guarding = false;
        airUsed = false;
        canProj = true;
        spawnProj = false;
        in = prev = 0;
        aiT = aiHold = aiPress = aiPressT = 0;
        for (int i = 0; i < NB; i++) buf[i] = 0;
        nsfx = 0;
        vsx = vsy = 1f;
        vrot = 0f;
        voy = 0f;
        landT = airT = guardT = 0;
        heavyB = false;
        lastF = actStart = -1;
        for (int i = 0; i < 8; i++) tAge[i] = 99;
        curFrame = prevFrame = null;
        frameT = 99;
    }

    private void snd(int id) {
        if (nsfx < sfx.length) sfx[nsfx++] = id;
    }

    /** Dipanggil tiap frame, termasuk saat hit-stop, supaya tombol tidak hilang. */
    void input(int mask) {
        in = mask;
        int pr = mask & ~prev;
        prev = mask;
        for (int i = 0; i < NB; i++) {
            if ((pr >> i & 1) != 0) buf[i] = 9;
            else if (buf[i] > 0) buf[i]--;
        }
    }

    private boolean want(int bit) {
        return buf[Integer.numberOfTrailingZeros(bit)] > 0;
    }

    private boolean use(int bit) {
        int i = Integer.numberOfTrailingZeros(bit);
        if (buf[i] > 0) {
            buf[i] = 0;
            return true;
        }
        return false;
    }

    boolean free() {
        return state == IDLE || state == WALK;
    }

    boolean ground() {
        return y >= gy() - 0.5f;
    }

    int frameIdx() {
        Mv m = MV[mv];
        int t = tick;
        for (int i = 0; i < m.du.length; i++) {
            if (t < m.du[i]) return i;
            t -= m.du[i];
        }
        return m.du.length - 1;
    }

    boolean attackActive() {
        if (state != ATK) return false;
        int f = frameIdx();
        return MV[mv].act[f];
    }

    /** Kotak hurt: {x0, y0, x1, y1}. */
    void hurtBox(float[] o) {
        float h = state == DOWN || state == KO ? 70f * sz : BODY * sz;
        o[0] = x - HALF * sz;
        o[1] = y - h;
        o[2] = x + HALF * sz;
        o[3] = y;
    }

    /** Kotak serang dari frame yang sedang tampil. */
    void hitBox(float[] o) {
        Mv m = MV[mv];
        float reach = atlas.fwd(m.fr[frameIdx()]) * SW * sz * HIT_SCALE;
        float a = x - face * 12f, b = x + face * reach;
        o[0] = Math.min(a, b);
        o[2] = Math.max(a, b);
        o[1] = y + m.hy0 * sz;
        o[3] = y + m.hy1 * sz;
    }

    String frame() {
        switch (state) {
            case IDLE:
                if (guarding) return guardT < 6 ? (guardT < 3 ? "gd0" : "gd1") : "gd" + (2 + (anim / 5) % 10);
                if (landT > 0) return "jp0";
                return IDLE_SEQ[(anim / 5) % 12];
            case WALK: {
                int dir = ((in & BR) != 0 ? 1 : 0) - ((in & BL) != 0 ? 1 : 0);
                int fi = ((int) walkPh) % 12;
                if (dir == face || dir == 0) return RUN[fi];
                return RUN[11 - fi];
            }
            case JUMP:
                if (airT < 3) return "jp0";
                if (vy < -12f) return "jp1";
                if (vy < -4f) return "jp2";
                if (vy < 3f) return "jp3";
                return "jp4";
            case ATK:
                return MV[mv].fr[frameIdx()];
            case HIT:
                return tick < 4 ? "hu0" : tick < 8 ? "hu1" : tick < 14 ? "hu2" : "hu3";
            case BLOCK:
                if (tick < 5) return heavyB ? "hu4" : "hu5";
                if (tick < 9) return "hu6";
                return "hu" + (7 + (anim / 5) % 5);
            case LAUNCH:
                if (vy < -10f) return "fl0";
                if (vy < -5f) return "fl1";
                if (vy < -1f) return "fl2";
                if (vy < 4f) return "fl3";
                if (gy() - y < 90f && vy > 4f) return "fl6";
                return vy < 9f ? "fl4" : "fl5";
            case DOWN:
                return tick < 5 ? "fl7" : tick < 8 ? "fl9" : tick < 12 ? "fl10" : tick < 28 ? "fl11" : "fl8";
            case KO:
                return tick < 5 ? "fl7" : tick < 8 ? "fl9" : tick < 12 ? "fl10" : "fl11";
            case WIN: {
                int t = tick / 5;
                if (t < 6) return "vc" + t;
                return "vc" + (6 + ((tick - 30) / 7) % 6);
            }
            case DASH:
                if (backDash) return tick < 10 ? "jp5" : "jp11";
                return tick < 3 ? "jp6" : tick < 13 ? "jp" + (7 + (tick / 2) % 4) : "jp11";
            default:
                return "id0";
        }
    }

    private void faceOpp() {
        if (opp != null) face = opp.x >= x ? 1 : -1;
    }

    void startAtk(int i) {
        Mv m = MV[i];
        if (!m.air) {
            if (!human) {
                faceOpp();
            } else {
                int d = dirNow();
                if (d != 0) face = d;
                else if (opp != null && Math.abs(opp.x - x) < 450f && Math.abs(opp.gz - gz) < 150f) faceOpp();
            }
        }
        if (i == M_B) cdB = human ? CD_B : CD_B * 3;
        if (i == M_C) cdC = human ? CD_C : CD_C * 3;
        for (int k = 0; k < 8; k++) hitTgt[k] = 0;
        state = ATK;
        mv = i;
        tick = 0;
        hitMask = 0;
        spawned = false;
        stun = 0;
        lastF = -1;
        if (m.cost > 0) meter = Math.max(0, meter - m.cost);
        if (m.invTicks > 0) inv = m.invTicks;
        if (m.air) airUsed = true;
        snd(m.sfx);
    }

    /** Aksi dari kondisi bebas (tanah) atau lompat. true bila ada aksi dimulai. */
    private boolean tryActions(int dir) {
        boolean air = !ground();
        if (air) {
            if (!airUsed && (want(BA) || want(BB) || want(BC))) {
                buf[Integer.numberOfTrailingZeros(BA)] = 0;
                buf[Integer.numberOfTrailingZeros(BB)] = 0;
                buf[Integer.numberOfTrailingZeros(BC)] = 0;
                startAtk(M_AIR);
                return true;
            }
            return false;
        }
        if (want(BD) && meter >= 100f) {
            use(BD);
            startAtk(M_D);
            return true;
        }
        if (cdB <= 0 && want(BB)) {
            use(BB);
            startAtk(M_B);
            return true;
        }
        if (want(BC) && canProj && cdC <= 0) {
            use(BC);
            startAtk(M_C);
            return true;
        }
        if (use(BA)) {
            startAtk(M_A1);
            return true;
        }
        if (use(BJUMP)) {
            state = JUMP;
            vy = -21f;
            vx = dir * 5.2f;
            vsx = 1.18f;
            vsy = 0.8f;
            airT = 0;
            airUsed = false;
            snd(Snd.JUMP);
            return true;
        }
        if (dashCool <= 0 && use(BDASH)) {
            if (human) {
                if (dir != 0) face = dir;
                backDash = false;
            } else {
                faceOpp();
                backDash = dir == -face;
            }
            inv = Math.max(inv, 10);
            state = DASH;
            tick = 0;
            snd(Snd.SWING);
            return true;
        }
        return false;
    }

    private void land() {
        y = gy();
        vy = 0;
        landed = true;
        vsx = 1.22f;
        vsy = 0.78f;
        snd(Snd.LAND);
    }

    void tick() {
        tick0();
        visual();
    }

    private void visual() {
        float tsx0 = 1f, tsy0 = 1f, tr = 0f, tvo = 0f;
        boolean pv = false;
        jit = 0f;
        switch (state) {
            case IDLE:
                tsy0 = 1f + 0.014f * (float) Math.sin(anim * 0.13f);
                tsx0 = 1f - 0.007f * (float) Math.sin(anim * 0.13f);
                break;
            case WALK: {
                int dir = ((in & BR) != 0 ? 1 : 0) - ((in & BL) != 0 ? 1 : 0);
                tsy0 = 1f + 0.016f * Math.abs((float) Math.sin(walkPh * 1.05f));
                tr = (dir == face ? 2.5f : -1.5f) * face;
                break;
            }
            case JUMP:
                tsy0 = 1f + Math.min(0.12f, Math.abs(vy) * 0.007f);
                tsx0 = 1f / (float) Math.sqrt(tsy0);
                tr = vx * 0.6f;
                break;
            case DASH:
                tsx0 = 1.08f;
                tsy0 = 0.94f;
                tr = (backDash ? -6f : 10f) * face;
                break;
            case ATK: {
                Mv m = MV[mv];
                int fi = frameIdx();
                if (m.act[fi]) {
                    tsx0 = 1.05f;
                    tsy0 = 0.97f;
                }
                if (m.lunge[fi] >= 3f) tr = 5f * face;
                break;
            }
            case HIT:
            case BLOCK:
                jit = (anim & 1) == 0 ? -3f : 3f;
                tr = -5f * face;
                break;
            case LAUNCH: {
                String cf = frame();
                if (cf.length() == 3 && cf.charAt(0) == 'f' && cf.charAt(2) <= '5') tvo = -105f;
                break;
            }
            default:
                break;
        }
        voy = tvo;
        vsx += (tsx0 - vsx) * 0.3f;
        vsy += (tsy0 - vsy) * 0.3f;
        vrot += (tr - vrot) * 0.35f;
        if (!pv && Math.abs(vrot) < 0.05f) vrot = 0f;
        String fr = frame();
        if (curFrame == null) curFrame = fr;
        if (!fr.equals(curFrame)) {
            prevFrame = curFrame;
            curFrame = fr;
            frameT = 0;
        } else if (frameT < 99) {
            frameT++;
        }
        for (int i = 0; i < 8; i++) if (tAge[i] < 99) tAge[i]++;
        boolean trail = state == DASH || (state == ATK && (MV[mv].lunge[frameIdx()] >= 3f || (mv == M_D && tick >= 14)))
                || (state == LAUNCH && Math.abs(vx) > 6f);
        if (trail && (anim & 1) == 0) {
            tIdx = (tIdx + 1) & 7;
            tx[tIdx] = x;
            ty[tIdx] = y;
            tsx[tIdx] = vsx;
            tsy[tIdx] = vsy;
            trot[tIdx] = vrot;
            tface[tIdx] = face;
            tFrame[tIdx] = fr;
            tAge[tIdx] = 0;
        }
    }

    private void tick0() {
        anim++;
        if (state != IDLE && state != WALK) wvx = wvz = 0f;
        if (landT > 0) landT--;
        if (flash > 0) flash--;
        if (inv > 0) inv--;
        if (dashCool > 0) dashCool--;
        if (cdB > 0) cdB--;
        if (cdC > 0) cdC--;
        if (comboT > 0) comboT--;
        int dir = ((in & BR) != 0 ? 1 : 0) - ((in & BL) != 0 ? 1 : 0);
        guarding = false;
        switch (state) {
            case IDLE:
            case WALK: {
                int zd = ((in & BDN) != 0 ? 1 : 0) - ((in & BU) != 0 ? 1 : 0);
                if (human) {
                    if (dir != 0) face = dir;
                } else {
                    faceOpp();
                }
                boolean back = !human && dir != 0 && dir == -face;
                if (tryActions(dir)) break;
                guarding = (in & BGUARD) != 0 || (back && threat);
                guardT = guarding ? guardT + 1 : 0;
                if (guarding) {
                    state = IDLE;
                    vx = 0;
                }
                float k = dir != 0 && zd != 0 ? 0.85f : 1f;
                float sp = human ? 1f : 0.9f;
                float tvx = guarding || dir == 0 ? 0f : dir * (dir == face ? WALK_F : WALK_B) * k * sp;
                float tvz = guarding ? 0f : zd * WALK_Z * k * sp;
                wvx += (tvx - wvx) * 0.18f;
                wvz += (tvz - wvz) * 0.18f;
                if (tvx == 0f && Math.abs(wvx) < 0.2f) wvx = 0f;
                if (tvz == 0f && Math.abs(wvz) < 0.2f) wvz = 0f;
                x += wvx;
                if (wvz != 0f) moveZ(wvz);
                walkPh += (Math.abs(wvx) + Math.abs(wvz) * 0.7f) / STRIDE;
                if (!guarding) state = Math.abs(wvx) > 0.7f || Math.abs(wvz) > 0.7f || dir != 0 || zd != 0 ? WALK : IDLE;
                break;
            }
            case JUMP: {
                vy += GRAV;
                x += vx;
                y += vy;
                airT++;
                if (y >= gy() && vy > 0) {
                    land();
                    landT = 5;
                    state = IDLE;
                    vx = 0;
                    break;
                }
                tryActions(dir);
                break;
            }
            case DASH: {
                tick++;
                float sp = backDash ? 12f - tick * 0.5f : 16f - tick * 0.5f;
                x += face * (backDash ? -sp : sp);
                moveZ((((in & BDN) != 0 ? 1 : 0) - ((in & BU) != 0 ? 1 : 0)) * 3f);
                if (tick < 8) inv = Math.max(inv, 1);
                int total = backDash ? 14 : 16;
                if (tick >= 8) {
                    if (want(BA) || want(BB) || want(BC) || want(BD)) {
                        if (tryActions(dir)) break;
                    }
                }
                if (tick >= total) {
                    state = IDLE;
                    dashCool = human ? 22 : 8;
                }
                break;
            }
            case ATK: {
                Mv m = MV[mv];
                tick++;
                int f = frameIdx();
                if (!m.air) {
                    x += face * m.lunge[f];
                    if (human && opp != null && Math.abs(opp.x - x) < 450f) {
                        float dz = opp.gz - gz;
                        if (Math.abs(dz) > 10f) moveZ(Math.max(-3.5f, Math.min(3.5f, dz)));
                    }
                } else {
                    vy += GRAV;
                    x += vx;
                    y += vy;
                    if (y >= gy() && vy > 0) {
                        land();
                        landT = 5;
                        state = IDLE;
                        vx = 0;
                        break;
                    }
                }
                if (f != lastF) {
                    lastF = f;
                    if (m.act[f]) actStart = f;
                }
                if (m.projFrame >= 0 && f >= m.projFrame && !spawned) {
                    spawned = true;
                    spawnProj = true;
                }
                if (hitMask != 0 && !m.air) {
                    if ((mv == M_A1 || mv == M_A2) && use(BA)) {
                        startAtk(mv + 1);
                        break;
                    }
                    if (mv <= M_A3 && cdB <= 0 && use(BB)) {
                        startAtk(M_B);
                        break;
                    }
                    if (mv <= M_A3 && canProj && cdC <= 0 && use(BC)) {
                        startAtk(M_C);
                        break;
                    }
                    if (mv <= M_B && meter >= 100f && use(BD)) {
                        startAtk(M_D);
                        break;
                    }
                }
                if (tick >= m.total()) {
                    if (m.air) {
                        state = JUMP;
                    } else {
                        state = IDLE;
                        vx = 0;
                    }
                }
                break;
            }
            case HIT:
            case BLOCK:
                tick++;
                x += vx;
                vx *= 0.82f;
                if (--stun <= 0) {
                    state = IDLE;
                    vx = 0;
                }
                break;
            case LAUNCH:
                vy += GRAV;
                x += vx;
                y += vy;
                if (y >= gy() && vy > 0) {
                    land();
                    vx *= 0.6f;
                    tick = 0;
                    state = ko ? KO : DOWN;
                    juggle = 0;
                    if (ko) snd(Snd.KO);
                }
                break;
            case DOWN:
                tick++;
                x += vx;
                vx *= 0.85f;
                if (tick > 40) {
                    state = IDLE;
                    inv = 24;
                    vx = 0;
                }
                break;
            case KO:
                tick++;
                x += vx;
                vx *= 0.88f;
                break;
            case WIN:
                tick++;
                break;
            default:
                break;
        }
    }

    void win() {
        state = WIN;
        tick = 0;
        vx = 0;
        guarding = false;
    }

    boolean canBlock() {
        return ground() && (state == BLOCK || ((state == IDLE || state == WALK) && guarding));
    }

    boolean hittable() {
        if (inv > 0) return false;
        if (state == KO || state == DOWN || state == WIN) return false;
        if (state == LAUNCH && juggle >= 3) return false;
        return true;
    }

    /** Terapkan serangan. Mengembalikan damage yang masuk. */
    float takeHit(Fighter a, Mv m, int f, boolean blocked) {
        boolean last = f == m.lastAct();
        float d = m.dmg[f] * a.dmgMul;
        if (blocked) {
            d *= 0.1f;
            hp = Math.max(1f, hp - d);
            state = BLOCK;
            heavyB = m.dmg[f] >= 60f;
            stun = m.stunBlock;
            vx = a.face * m.push * 0.9f;
            tick = 0;
            meter = Math.min(100f, meter + 3f);
            a.meter = Math.min(100f, a.meter + 2f);
            return d;
        }
        a.combo++;
        d *= Math.max(0.5f, 1f - 0.06f * (a.combo - 1));
        a.comboT = 100;
        hp -= d;
        a.meter = Math.min(100f, a.meter + d * 0.2f);
        meter = Math.min(100f, meter + d * 0.08f);
        flash = 6;
        boolean air = !ground() || state == LAUNCH;
        boolean launch = (last && m.launch < 0f) || air;
        if (hp <= 0f) {
            hp = 0f;
            ko = true;
            launch = true;
        }
        if (state == LAUNCH) juggle++;
        if (launch) {
            state = LAUNCH;
            float lv = m.launch < 0f ? m.launch : -8f;
            if (air) lv = Math.max(lv, -9f);
            vy = ko ? -13f : lv;
            vx = a.face * (m.push + (last ? 2f : 0f)) * (ko ? 1.4f : 1f);
            y = Math.min(y, gy() - 2f);
        } else {
            state = HIT;
            stun = m.stunHit;
            vx = a.face * m.push * (last ? 1f : 0.3f);
        }
        tick = 0;
        hitMask = 0;
        spawned = true;
        guarding = false;
        snd(d > 80f ? Snd.HIT2 : Snd.HIT);
        return d;
    }

    // ===================== AI =====================
    int ai(int diff) {
        if (opp == null) return 0;
        if (state == ATK && hitMask != 0 && MV[mv].lastAct() >= 0 && mv <= M_A2) {
            if (aiPressT <= 0 && RND.nextFloat() < 0.12f + 0.08f * diff) aiPressT = 2;
            if (aiPressT > 0) {
                aiPressT--;
                return BA;
            }
        }
        if (aiT > 0) {
            aiT--;
            int o = aiHold;
            if (aiPress != 0) {
                o |= aiPress;
                aiPress = 0;
            }
            return o;
        }
        float dx = opp.x - x, ad = Math.abs(dx), dz = opp.gz - gz;
        int toward = dx > 0 ? BR : BL, away = dx > 0 ? BL : BR;
        int zm = Math.abs(dz) > 24f ? (dz > 0 ? BDN : BU) : 0;
        float r = RND.nextFloat();
        int[] react = {22, 13, 7};
        int hold = 0, press = 0;
        aiT = react[diff] + RND.nextInt(react[diff]);
        boolean oppAtk = opp.state == ATK && ad < 330f && Math.abs(dz) < 70f;
        float blockChance = diff == 0 ? 0.2f : diff == 1 ? 0.4f : 0.6f;
        if (!ground()) {
            hold = toward;
            if (r < 0.3f) press = BA;
        } else if (oppAtk && RND.nextFloat() < blockChance) {
            hold = away | BGUARD;
            aiT = 14;
        } else if (!aggro) {
            if (ad < 300f) hold = away;
            else if (ad > 560f) hold = toward;
            else if (r < 0.3f) hold = BU;
            else if (r < 0.6f) hold = BDN;
            aiT = 16 + RND.nextInt(20);
        } else if (ad > 430f) {
            hold = toward | zm;
            if (r < 0.1f && canProj && cdC <= 0) press = BC;
            else if (r < 0.18f) press = BDASH;
        } else if (ad > 240f || Math.abs(dz) > 45f) {
            hold = (ad > 200f ? toward : 0) | zm;
            if (r < 0.12f && canProj && cdC <= 0) press = BC;
        } else {
            if (r < 0.5f) press = BA;
            else if (r < 0.62f && cdB <= 0) press = BB;
            else if (r < 0.72f) {
                hold = away | BGUARD;
                aiT = 12;
            } else if (r < 0.8f) {
                hold = away;
                press = BDASH;
            } else hold = zm;
        }
        aiHold = hold;
        aiPress = press;
        if (press != 0) aiT = Math.max(aiT, 3);
        int o = hold | press;
        aiPress = 0;
        return o;
    }
}
