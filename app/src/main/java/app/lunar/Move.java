package app.lunar;

/** Data satu jurus. Semua waktu dalam frame (60 fps). */
final class Move {
    int startup, active, recovery;
    float dmg, reach, hy0, hy1, push, launch, lunge;
    int stunHit, stunBlock, rank, hitstop;
    boolean proj, beam, air;
    float a0, a1, cost, speed, size;
    int life;

    static Move m(int su, int ac, int rec, float dmg, float reach, float push, int stunHit, int stunBlock, int rank, int hitstop,
                  float a0, float a1) {
        Move v = new Move();
        v.startup = su;
        v.active = ac;
        v.recovery = rec;
        v.dmg = dmg;
        v.reach = reach;
        v.push = push;
        v.stunHit = stunHit;
        v.stunBlock = stunBlock;
        v.rank = rank;
        v.hitstop = hitstop;
        v.a0 = a0;
        v.a1 = a1;
        v.hy0 = -175;
        v.hy1 = -20;
        return v;
    }
}
