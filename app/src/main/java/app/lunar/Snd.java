package app.lunar;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;

import java.util.Random;

/** Suara buatan kode: efek serangan dan musik latar. */
final class Snd {
    static final int SWING = 0, SWING2 = 1, HIT = 2, HIT2 = 3, BLOCK = 4, PROJ = 5, KO = 6, ULT = 7, JUMP = 8, CLICK = 9,
            LAND = 10, BEAM = 11, BELL = 12, N = 13;
    private static final int SR = 22050;
    private final short[][] fx = new short[N][];
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random(5);
    private AudioTrack music;
    private short[] musicBuf;
    volatile boolean ready;
    float vol = 1f, musVol = 0.6f;
    private volatile boolean stopped;
    private int active;

    private short[] mk(float[] a, float peak) {
        float mx = 0.0001f;
        for (float v : a) mx = Math.max(mx, Math.abs(v));
        short[] o = new short[a.length];
        for (int i = 0; i < a.length; i++) o[i] = (short) (a[i] / mx * 32000f * peak);
        return o;
    }

    private float n() {
        return rnd.nextFloat() * 2f - 1f;
    }

    private float[] sw(double secs, double f0, double f1, double decay, double noise) {
        float[] a = new float[(int) (SR * secs)];
        double ph = 0;
        float y = 0;
        for (int i = 0; i < a.length; i++) {
            double t = i / (double) SR;
            double f = f0 + (f1 - f0) * (t / secs);
            ph += 2 * Math.PI * f / SR;
            y += (n() - y) * 0.4f;
            double e = Math.exp(-t * decay);
            a[i] = (float) ((Math.sin(ph) * (1 - noise) + y * noise) * e);
        }
        return a;
    }

    void init() {
        new Thread(() -> {
            try {
                fx[SWING] = mk(sw(0.16, 1200, 300, 18, 0.9), 0.4f);
                fx[SWING2] = mk(sw(0.24, 1000, 180, 11, 0.85), 0.5f);
                float[] h1 = sw(0.22, 160, 50, 14, 0.5);
                fx[HIT] = mk(h1, 0.8f);
                float[] h2 = sw(0.4, 120, 36, 8, 0.45);
                float[] hb = sw(0.4, 1500, 300, 12, 0.9);
                for (int i = 0; i < h2.length; i++) h2[i] += hb[i] * 0.6f;
                fx[HIT2] = mk(h2, 1f);
                float[] bl = new float[(int) (SR * 0.35)];
                for (int i = 0; i < bl.length; i++) {
                    double t = i / (double) SR;
                    bl[i] = (float) ((Math.sin(2 * Math.PI * 1320 * t) + 0.6 * Math.sin(2 * Math.PI * 2210 * t)
                            + 0.4 * Math.sin(2 * Math.PI * 3100 * t)) * Math.exp(-t * 14));
                }
                fx[BLOCK] = mk(bl, 0.55f);
                fx[PROJ] = mk(sw(0.45, 300, 1100, 5, 0.3), 0.5f);
                float[] ko = sw(1.2, 90, 28, 3, 0.35);
                fx[KO] = mk(ko, 1f);
                float[] ult = sw(0.7, 200, 1800, 3, 0.2);
                fx[ULT] = mk(ult, 0.7f);
                fx[JUMP] = mk(sw(0.14, 400, 800, 20, 0.7), 0.25f);
                fx[CLICK] = mk(sw(0.07, 900, 600, 40, 0.1), 0.5f);
                fx[LAND] = mk(sw(0.1, 90, 50, 30, 0.6), 0.3f);
                fx[BEAM] = mk(sw(0.5, 120, 260, 2.2, 0.55), 0.8f);
                float[] bell = new float[(int) (SR * 1.6)];
                for (int i = 0; i < bell.length; i++) {
                    double t = i / (double) SR;
                    bell[i] = (float) ((Math.sin(2 * Math.PI * 523 * t) + 0.5 * Math.sin(2 * Math.PI * 1047 * t * 1.003)
                            + 0.3 * Math.sin(2 * Math.PI * 1570 * t)) * Math.exp(-t * 2.4));
                }
                fx[BELL] = mk(bell, 0.5f);
                ready = true;
                musicBuf = genMusic();
                startMusic();
            } catch (Throwable e) {
                // tanpa suara
            }
        }, "snd-init").start();
    }

    private short[] genMusic() {
        double bpm = 140;
        double beat = 60.0 / bpm;
        int bars = 8;
        double secs = beat * 4 * bars;
        int n = (int) (secs * SR);
        float[] a = new float[n];
        double[] root = {55.0, 55.0, 43.65, 43.65, 65.41, 65.41, 49.0, 49.0};
        double[][] ch = {{220, 261.6, 329.6}, {220, 261.6, 329.6}, {174.6, 220, 261.6}, {174.6, 220, 261.6},
                {261.6, 329.6, 392}, {261.6, 329.6, 392}, {196, 246.9, 293.7}, {196, 246.9, 293.7}};
        double[] mel = {659.3, 587.3, 523.3, 587.3, 659.3, 784, 880, 784};
        for (int b = 0; b < bars; b++) {
            for (int e = 0; e < 8; e++) {
                double t0 = (b * 4 + e * 0.5) * beat;
                int s = (int) (t0 * SR);
                int len = (int) (beat * 0.5 * SR);
                double f = root[b] * (e % 4 == 3 ? 2 : 1);
                for (int j = 0; j < len && s + j < n; j++) {
                    double t = j / (double) SR;
                    double env = Math.exp(-t * 6);
                    double saw = 2 * ((f * t) % 1.0) - 1;
                    a[s + j] += (float) (saw * env * 0.35 + Math.sin(2 * Math.PI * f * t) * env * 0.4);
                }
                // arpeggio
                double af = ch[b][(e + (e > 3 ? 1 : 0)) % 3] * (e % 2 == 0 ? 1 : 2);
                for (int j = 0; j < len && s + j < n; j++) {
                    double t = j / (double) SR;
                    double env = Math.exp(-t * 9);
                    double sq = Math.sin(2 * Math.PI * af * t) > 0 ? 1 : -1;
                    a[s + j] += (float) (sq * env * 0.07);
                }
                // hi-hat
                for (int j = 0; j < SR / 30 && s + j < n; j++) a[s + j] += n() * (float) Math.exp(-j / (SR / 120.0)) * 0.12f;
            }
            for (int q = 0; q < 4; q++) {
                int s = (int) ((b * 4 + q) * beat * SR);
                for (int j = 0; j < SR / 6 && s + j < n; j++) {
                    double t = j / (double) SR;
                    double f = 120 * Math.exp(-t * 18) + 45;
                    a[s + j] += (float) (Math.sin(2 * Math.PI * f * t) * Math.exp(-t * 11) * 0.9);
                }
                if (q % 2 == 1) {
                    for (int j = 0; j < SR / 8 && s + j < n; j++) a[s + j] += n() * (float) Math.exp(-j / (SR / 40.0)) * 0.3f;
                }
            }
            // melodi tiap dua bar
            if (b % 2 == 0) {
                for (int e = 0; e < 4; e++) {
                    int s = (int) ((b * 4 + e * 2) * beat * SR);
                    double f = mel[(b + e) % mel.length];
                    int len = (int) (beat * 2 * SR);
                    for (int j = 0; j < len && s + j < n; j++) {
                        double t = j / (double) SR;
                        double env = Math.exp(-t * 2.0) * Math.min(1, t * 80);
                        double v = Math.sin(2 * Math.PI * f * t + 0.6 * Math.sin(2 * Math.PI * f * 2 * t) * env);
                        a[s + j] += (float) (v * env * 0.14);
                    }
                }
            }
        }
        return mk(a, 0.5f);
    }

    private void startMusic() {
        if (musicBuf == null || stopped) return;
        try {
            music = new AudioTrack(AudioManager.STREAM_MUSIC, SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    musicBuf.length * 2, AudioTrack.MODE_STATIC);
            music.write(musicBuf, 0, musicBuf.length);
            music.setLoopPoints(0, musicBuf.length, -1);
            music.setVolume(musVol);
            music.play();
        } catch (Throwable e) {
            music = null;
        }
    }

    void setVolumes(float v, float m) {
        vol = v;
        musVol = m;
        try {
            if (music != null) music.setVolume(m);
        } catch (Throwable e) {
            // abaikan
        }
    }

    void pauseMusic(boolean p) {
        try {
            if (music != null) {
                if (p) music.pause();
                else music.play();
            }
        } catch (Throwable e) {
            // abaikan
        }
    }

    void play(int id) {
        if (!ready || id < 0 || id >= N || fx[id] == null || vol <= 0f || active > 10) return;
        final short[] d = fx[id];
        try {
            final AudioTrack t = new AudioTrack(AudioManager.STREAM_MUSIC, SR, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, d.length * 2, AudioTrack.MODE_STATIC);
            t.write(d, 0, d.length);
            t.setVolume(vol);
            t.play();
            active++;
            h.postDelayed(() -> {
                try {
                    t.release();
                } catch (Throwable e) {
                    // abaikan
                }
                active--;
            }, d.length * 1000L / SR + 150);
        } catch (Throwable e) {
            // abaikan
        }
    }

    void release() {
        stopped = true;
        try {
            if (music != null) {
                music.stop();
                music.release();
            }
        } catch (Throwable e) {
            // abaikan
        }
    }
}
