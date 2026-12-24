import com.roger.rvtuner.PitchDetector;
import com.roger.rvtuner.Tuning;
import com.roger.rvtuner.InTuneBeepGate;
import com.roger.rvtuner.StringSoundFilter;
import com.roger.rvtuner.MeterLights;
import com.roger.rvtuner.ReferenceTone;
import com.roger.rvtuner.TunerUi;
import com.roger.rvtuner.ChordDetector;
import java.util.Random;

/** Synthetic tests: pure sines, guitar-like harmonics, detuned strings, noise, silence. */
public class PitchTest {
    static int pass = 0, fail = 0;
    static final int SR = 44100, N = 4096;

    static float[] tone(double hz, double amp, boolean harmonics, double noise, long seed) {
        float[] x = new float[N];
        Random r = new Random(seed);
        for (int i = 0; i < N; i++) {
            double t = (double) i / SR;
            double v = Math.sin(2 * Math.PI * hz * t);
            if (harmonics) v += 0.6 * Math.sin(2 * Math.PI * hz * 2 * t + 0.4)
                              + 0.3 * Math.sin(2 * Math.PI * hz * 3 * t + 1.1)
                              + 0.15 * Math.sin(2 * Math.PI * hz * 4 * t)
                              + 0.08 * Math.sin(2 * Math.PI * hz * 5 * t);
            double scale = harmonics ? amp / 2.13 : amp;
            x[i] = (float) (v * scale * Math.exp(-1.2 * t) + (r.nextDouble() * 2 - 1) * noise);
        }
        return x;
    }

    static void check(String name, float[] x, double expectHz, double tolCents) {
        PitchDetector.Result r = PitchDetector.detect(x, SR);
        if (r == null) { System.out.printf("FAIL %-34s -> null (expected %.2f Hz)%n", name, expectHz); fail++; return; }
        double cents = PitchDetector.centsBetween(r.hz, expectHz);
        boolean ok = Math.abs(cents) <= tolCents;
        System.out.printf("%s %-34s -> %8.2f Hz  (%+.1f cents, conf %.2f)%n", ok ? "PASS" : "FAIL", name, r.hz, cents, r.confidence);
        if (ok) pass++; else fail++;
    }

    static void expect(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (ok) pass++; else fail++;
    }

    /** Tuning up through center and out the other side, never settling. */
    static boolean passingThrough() {
        InTuneBeepGate g = new InTuneBeepGate();
        double[] cents = {-40, -20, -8, -2, 3, 9, 20, 40};
        for (int i = 0; i < cents.length; i++)
            if (g.update(2, cents[i], 1000 + i * 100L)) return false;
        return true;
    }


    // ---- Whole sounds over time, fed through detector + StringSoundFilter
    // exactly as the app does (4096-sample window, 1024 hop). ----

    static final class Stream {
        int shown = 0; long firstMs = -1; double lastHz = 0;
    }

    static Stream runStream(double[] sig0, int selected) {
        return runStream(sig0, selected, 0);
    }

    static Stream runStream(double[] sig0, int selected, int capo) {
        return runStream(sig0, selected, capo, false);
    }

    static Stream runStream(double[] sig0, int selected, int capo, boolean standard) {
        double[] sig = new double[sig0.length + SR / 5];   // 200 ms of quiet first
        System.arraycopy(sig0, 0, sig, SR / 5, sig0.length);
        StringSoundFilter f = new StringSoundFilter();
        Stream out = new Stream();
        for (int s = 0; s + N <= sig.length; s += 1024) {
            float[] w = new float[N];
            for (int i = 0; i < N; i++) w[i] = (float) sig[s + i];
            PitchDetector.Result r = PitchDetector.detect(w, SR);
            if (r == null) continue;
            long now = (s + N) * 1000L / SR;
            if (f.accept(r, now, selected, capo, standard)) {
                out.shown++; out.lastHz = r.hz;
                if (out.firstMs < 0) out.firstMs = now - 200;
            }
        }
        return out;
    }

    /** Plucked string: fast attack, harmonics that fade faster than the fundamental. */
    static double[] guitar(double f0, double dur, double amp, double noise, long seed,
                           double fund, double decay, boolean bright, double glideCents) {
        int n = (int) (dur * SR); double[] x = new double[n]; Random r = new Random(seed);
        double[] normal = {1, 0.85, 0.55, 0.38, 0.26, 0.18, 0.13, 0.10, 0.07, 0.05, 0.04, 0.03};
        double phase = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR;
            // Optional tuning-peg glide, starting at 0.7 s over 0.8 s.
            double g = glideCents * Math.max(0, Math.min(1, (t - 0.7) / 0.8));
            phase += 2 * Math.PI * f0 * Math.pow(2, g / 1200) / SR;
            double v = 0;
            int harmonics = bright ? 16 : normal.length;
            for (int k = 1; k <= harmonics; k++) {
                double a = bright ? (k == 1 ? fund : 0.9 / Math.sqrt(k))
                                  : (k == 1 ? fund : normal[k - 1]);
                v += a * Math.sin(k * phase + k * 0.7) * Math.exp(-t * decay * (0.7 + 0.35 * k));
            }
            x[i] = v / 2.2 * amp * Math.min(1, t / 0.004) + (r.nextDouble() * 2 - 1) * noise;
        }
        return x;
    }
    static double[] guitar(double f0) { return guitar(f0, 1.8, 0.6, 0.002, 1, 1.0, 1.0, false, 0); }

    static double formant(double f, double[] F) {
        double[] G = {1.0, 0.6, 0.25}, B = {90, 110, 160};
        double g = 0.12;
        for (int i = 0; i < F.length; i++) { double d = (f - F[i]) / (B[i] / 2); g += G[i] / (1 + d * d); }
        return g;
    }

    /**
     * Formant voice. Mode 0: held straight note; 1: vibrato; 2: speech —
     * syllables whose pitch slides, separated by consonant noise and gaps.
     */
    static double[] voice(double base, double dur, int mode, long seed, double[] F,
                          double vibratoCents, double cycle) {
        int n = (int) (dur * SR); double[] x = new double[n]; Random r = new Random(seed);
        double phase = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR, f0 = base, env = 1, noise = 0.012;
            if (mode == 1) f0 = base * Math.pow(2, vibratoCents * Math.sin(2 * Math.PI * 5.5 * t) / 1200);
            if (mode == 2) {
                double c = t % cycle; int syl = (int) (t / cycle);
                double[] starts = {118, 142, 105, 135, 122, 98, 148, 112};
                double[] ends   = {96, 118, 132, 104, 145, 88, 120, 100};
                double s = starts[syl % 8] * base / 120, e = ends[syl % 8] * base / 120;
                double vowel = cycle * 0.55;
                if (c < vowel) { f0 = s + (e - s) * c / vowel; env = Math.sin(Math.PI * c / vowel); }
                else if (c < cycle * 0.72) { env = 0; noise = 0.10; }   // consonant
                else { env = 0; noise = 0.004; }                        // gap
            } else {
                env = Math.min(1, t / 0.08) * Math.min(1, Math.max(0, (dur - t) / 0.08));
            }
            phase += 2 * Math.PI * f0 / SR;
            double v = 0;
            for (int k = 1; k * f0 < 5000; k++)
                v += Math.sin(k * phase + k * 0.3) * formant(k * f0, F) / (0.35 * k * k + 0.65 * k);
            x[i] = v * 0.35 * env + (r.nextDouble() * 2 - 1) * noise * (mode == 2 ? 1 : env + 0.1);
        }
        return x;
    }

    static double[] noiseStream(double dur, boolean pink, long seed) {
        int n = (int) (dur * SR); double[] x = new double[n]; Random r = new Random(seed);
        double b0 = 0, b1 = 0, b2 = 0;
        for (int i = 0; i < n; i++) {
            double w = r.nextDouble() * 2 - 1;
            if (pink) {
                b0 = 0.997 * b0 + 0.029 * w; b1 = 0.985 * b1 + 0.032 * w; b2 = 0.95 * b2 + 0.048 * w;
                x[i] = (b0 + b1 + b2 + w * 0.05) * 1.2;
            } else x[i] = w * 0.2;
        }
        return x;
    }

    static double[] hum(double f0, double dur) {
        int n = (int) (dur * SR); double[] x = new double[n];
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR;
            x[i] = 0.15 * Math.sin(2 * Math.PI * f0 * t) + 0.10 * Math.sin(2 * Math.PI * 2 * f0 * t)
                 + 0.05 * Math.sin(2 * Math.PI * 3 * f0 * t) + 0.03 * Math.sin(2 * Math.PI * 4 * f0 * t);
        }
        return x;
    }

    static double[] mix(double[] a, double[] b, double gainB) {
        double[] x = new double[Math.max(a.length, b.length)];
        for (int i = 0; i < x.length; i++)
            x[i] = (i < a.length ? a[i] : 0) + gainB * (i < b.length ? b[i] : 0);
        return x;
    }

    /** TV in the background: dialogue over changing music chords and room noise. */
    static double[] tv() {
        double dur = 3.0; int n = (int) (dur * SR); double[] music = new double[n];
        double[] roots = {98, 87.3, 110, 82.4, 98};
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR, root = roots[Math.min(roots.length - 1, (int) (t / 0.6))];
            for (double m : new double[]{1, 1.25, 1.5, 2, 2.5, 3})
                music[i] += 0.05 * Math.sin(2 * Math.PI * root * m * t);
        }
        return mix(mix(voice(130, dur, 2, 14, new double[]{730, 1090, 2440}, 0, 0.32), music, 1.0),
                   noiseStream(dur, true, 15), 0.15);
    }

    /** Knocks and bumps around the room. */
    static double[] bumps() {
        int n = 2 * SR; double[] x = new double[n]; Random r = new Random(16);
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR, c = t % 0.45;
            x[i] = (r.nextDouble() * 2 - 1) * 0.35 * Math.exp(-c * 45)
                 + 0.2 * Math.sin(2 * Math.PI * 90 * t) * Math.exp(-c * 30);
        }
        return x;
    }

    static void expectString(String name, double[] sig, int selected, double expectHz, double tolCents) {
        expectString(name, sig, selected, 0, expectHz, tolCents);
    }

    static void expectString(String name, double[] sig, int selected, int capo,
                             double expectHz, double tolCents) {
        Stream s = runStream(sig, selected, capo);
        boolean ok = s.shown >= 10 && Math.abs(PitchDetector.centsBetween(s.lastHz, expectHz)) <= tolCents;
        System.out.printf("%s %-42s shown=%d first=%dms last=%.1fHz%n",
                ok ? "PASS" : "FAIL", name, s.shown, s.firstMs, s.lastHz);
        if (ok) pass++; else fail++;
    }

    static void expectRejected(String name, double[] sig, int selected) {
        expectRejected(name, sig, selected, 0);
    }

    static void expectStringMode(String name, double[] sig, int selected, int capo,
                                 boolean standard, double expectHz, double tolCents) {
        Stream s = runStream(sig, selected, capo, standard);
        boolean ok = s.shown >= 10 && Math.abs(PitchDetector.centsBetween(s.lastHz, expectHz)) <= tolCents;
        System.out.printf("%s %-42s shown=%d first=%dms last=%.1fHz%n",
                ok ? "PASS" : "FAIL", name, s.shown, s.firstMs, s.lastHz);
        if (ok) pass++; else fail++;
    }

    static void expectRejectedMode(String name, double[] sig, int selected, int capo,
                                   boolean standard) {
        Stream s = runStream(sig, selected, capo, standard);
        boolean ok = s.shown == 0;
        System.out.printf("%s %-42s shown=%d%n", ok ? "PASS" : "FAIL", name, s.shown);
        if (ok) pass++; else fail++;
    }

    static void expectRejected(String name, double[] sig, int selected, int capo) {
        Stream s = runStream(sig, selected, capo);
        boolean ok = s.shown == 0;
        System.out.printf("%s %-42s shown=%d%n", ok ? "PASS" : "FAIL", name, s.shown);
        if (ok) pass++; else fail++;
    }


    // ---- Chord detector gate (v2.2): strums prove themselves, voice does not ----

    /** A strummed chord shape at Roger's lowered tuning, strings struck in turn. */
    static double[] strum(int[] frets, double amp, double decay) {
        return strum(frets, amp, decay, 0);
    }

    /** Same shape with a capo on: every string sounds capo semitones higher. */
    static double[] strum(int[] frets, double amp, double decay, int capo) {
        return strum(frets, amp, decay, capo, false);
    }

    /** Same shape in standard A440 (no 75-cent drop) when standard is true. */
    static double[] strum(int[] frets, double amp, double decay, int capo, boolean standard) {
        int[] open = {40, 45, 50, 55, 59, 64};   // E A D G B e as MIDI notes
        double[] x = new double[2 * SR];
        int idx = 0;
        for (int str = 0; str < 6; str++) {
            if (frets[str] < 0) continue;
            double hz = 440 * Math.pow(2, (open[str] + frets[str] - 69) / 12.0)
                    * Math.pow(2, (standard ? 0 : -0.75) / 12)  // his ~75-cents-flat tuning
                    * Math.pow(2, capo / 12.0);  // capo raises the sounding pitch
            double[] g = guitar(hz, 1.8, amp, 0.001, 10 + str, 1.0, decay, false, 0);
            int off = (int) (idx++ * 0.012 * SR);
            for (int i = 0; i < g.length && off + i < x.length; i++) x[off + i] += g[i];
        }
        return x;
    }

    static double[] concat(double[]... parts) {
        int len = 0;
        for (double[] part : parts) len += part.length;
        double[] x = new double[len];
        int o = 0;
        for (double[] part : parts) {
            System.arraycopy(part, 0, x, o, part.length);
            o += part.length;
        }
        return x;
    }

    /** Feed a whole sound through the chord gate exactly as the app does. */
    static java.util.List<String> runChordStream(double[] sig0) {
        return runChordStream(sig0, 0);
    }

    static java.util.List<String> runChordStream(double[] sig0, int capo) {
        return runChordStream(sig0, capo, false);
    }

    static java.util.List<String> runChordStream(double[] sig0, int capo, boolean standard) {
        double[] sig = new double[sig0.length + SR / 5];   // 200 ms of quiet first
        System.arraycopy(sig0, 0, sig, SR / 5, sig0.length);
        ChordDetector.Gate gate = new ChordDetector.Gate();
        gate.setCapo(capo);
        gate.setStandard(standard);
        java.util.List<String> out = new java.util.ArrayList<>();
        for (int s = 0; s + N <= sig.length; s += 1024) {
            float[] w = new float[N];
            for (int i = 0; i < N; i++) w[i] = (float) sig[s + i];
            ChordDetector.Result r = gate.feed(w, SR, (s + N) * 1000L / SR);
            if (r != null) out.add(r.name);
        }
        return out;
    }

    static void expectChord(String name, double[] sig, String... expected) {
        expectChordCapo(name, sig, 0, expected);
    }

    static void expectChordCapo(String name, double[] sig, int capo, String... expected) {
        java.util.List<String> got = runChordStream(sig, capo);
        boolean ok = got.equals(java.util.Arrays.asList(expected));
        System.out.printf("%s %-42s -> %s%n", ok ? "PASS" : "FAIL", name, got);
        if (ok) pass++; else fail++;
    }

    static void expectChordMode(String name, double[] sig, int capo, boolean standard,
                                String... expected) {
        java.util.List<String> got = runChordStream(sig, capo, standard);
        boolean ok = got.equals(java.util.Arrays.asList(expected));
        System.out.printf("%s %-42s -> %s%n", ok ? "PASS" : "FAIL", name, got);
        if (ok) pass++; else fail++;
    }

    /** Chord stream with one action (capo change, reset) fired mid-stream. */
    static java.util.List<String> runChordStreamAction(double[] sig0, int capo,
            long actionAtMs, java.util.function.Consumer<ChordDetector.Gate> action) {
        return runChordStreamAction(sig0, capo, false, actionAtMs, action);
    }

    static java.util.List<String> runChordStreamAction(double[] sig0, int capo, boolean standard,
            long actionAtMs, java.util.function.Consumer<ChordDetector.Gate> action) {
        double[] sig = new double[sig0.length + SR / 5];
        System.arraycopy(sig0, 0, sig, SR / 5, sig0.length);
        ChordDetector.Gate gate = new ChordDetector.Gate();
        gate.setCapo(capo);
        gate.setStandard(standard);
        java.util.List<String> out = new java.util.ArrayList<>();
        boolean fired = false;
        for (int s = 0; s + N <= sig.length; s += 1024) {
            float[] w = new float[N];
            for (int i = 0; i < N; i++) w[i] = (float) sig[s + i];
            long now = (s + N) * 1000L / SR;
            if (!fired && now >= actionAtMs) { action.accept(gate); fired = true; }
            ChordDetector.Result r = gate.feed(w, SR, now);
            if (r != null) out.add(r.name);
        }
        return out;
    }

    static void expectChordAction(String name, double[] sig, int capo, long atMs,
            java.util.function.Consumer<ChordDetector.Gate> action, String... expected) {
        java.util.List<String> got = runChordStreamAction(sig, capo, atMs, action);
        boolean ok = got.equals(java.util.Arrays.asList(expected));
        System.out.printf("%s %-42s -> %s%n", ok ? "PASS" : "FAIL", name, got);
        if (ok) pass++; else fail++;
    }

    static void expectChordActionStd(String name, double[] sig, int capo, boolean standard,
            long atMs, java.util.function.Consumer<ChordDetector.Gate> action,
            String... expected) {
        java.util.List<String> got = runChordStreamAction(sig, capo, standard, atMs, action);
        boolean ok = got.equals(java.util.Arrays.asList(expected));
        System.out.printf("%s %-42s -> %s%n", ok ? "PASS" : "FAIL", name, got);
        if (ok) pass++; else fail++;
    }


    // ---- Nylon strings (v2.7): softer, warmer, faster-fading ----
    /** Classical nylon string: fundamental-dominant, few harmonics, fast fade. */
    static double[] nylonString(double f0, double dur, double amp, long seed) {
        int n = (int) (dur * SR); double[] x = new double[n]; Random r = new Random(seed);
        double[] amps = {1.0, 0.38, 0.16, 0.07, 0.03, 0.015};
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR;
            double v = 0;
            for (int k = 1; k <= amps.length; k++)
                v += amps[k - 1] * Math.sin(2 * Math.PI * k * f0 * t + k * 0.7)
                        * Math.exp(-t * (1.5 + 0.55 * k));
            x[i] = v / 1.6 * amp * Math.min(1, t / 0.006) + (r.nextDouble() * 2 - 1) * 0.001;
        }
        return x;
    }

    /** Strummed chord shape on nylon strings. */
    static double[] strumNylon(int[] frets, double amp, int capo, boolean standard) {
        int[] open = {40, 45, 50, 55, 59, 64};
        double[] x = new double[2 * SR];
        int idx = 0;
        for (int str = 0; str < 6; str++) {
            if (frets[str] < 0) continue;
            double hz = 440 * Math.pow(2, (open[str] + frets[str] - 69) / 12.0)
                    * Math.pow(2, (standard ? 0 : -0.75) / 12)
                    * Math.pow(2, capo / 12.0);
            double[] g = nylonString(hz, 1.8, amp, 30 + str);
            int off = (int) (idx++ * 0.014 * SR);
            for (int i = 0; i < g.length && off + i < x.length; i++) x[off + i] += g[i];
        }
        return x;
    }

    static java.util.List<String> runChordStreamNylon(double[] sig0, int capo,
                                                      boolean standard, boolean nylon) {
        double[] sig = new double[sig0.length + SR / 5];
        System.arraycopy(sig0, 0, sig, SR / 5, sig0.length);
        ChordDetector.Gate gate = new ChordDetector.Gate();
        gate.setCapo(capo);
        gate.setStandard(standard);
        gate.setNylon(nylon);
        java.util.List<String> out = new java.util.ArrayList<>();
        for (int s0 = 0; s0 + N <= sig.length; s0 += 1024) {
            float[] w = new float[N];
            for (int i = 0; i < N; i++) w[i] = (float) sig[s0 + i];
            ChordDetector.Result r = gate.feed(w, SR, (s0 + N) * 1000L / SR);
            if (r != null) out.add(r.name);
        }
        return out;
    }

    static void expectChordNylon(String name, double[] sig, int capo, boolean standard,
                                 String... expected) {
        java.util.List<String> got = runChordStreamNylon(sig, capo, standard, true);
        boolean ok = got.equals(java.util.Arrays.asList(expected));
        System.out.printf("%s %-42s -> %s%n", ok ? "PASS" : "FAIL", name, got);
        if (ok) pass++; else fail++;
    }

    static Stream runStreamNylon(double[] sig0, int selected, int capo, boolean standard) {
        double[] sig = new double[sig0.length + SR / 5];
        System.arraycopy(sig0, 0, sig, SR / 5, sig0.length);
        StringSoundFilter f = new StringSoundFilter();
        Stream out = new Stream();
        for (int s0 = 0; s0 + N <= sig.length; s0 += 1024) {
            float[] w = new float[N];
            for (int i = 0; i < N; i++) w[i] = (float) sig[s0 + i];
            PitchDetector.Result r = PitchDetector.detect(w, SR);
            if (r == null) continue;
            long now = (s0 + N) * 1000L / SR;
            if (f.accept(r, now, selected, capo, standard, true)) {
                out.shown++; out.lastHz = r.hz;
                if (out.firstMs < 0) out.firstMs = now - 200;
            }
        }
        return out;
    }

    public static void main(String[] a) {
        double[] strings = Tuning.FREQS;   // easier tuning, high e 315.63 Hz, all strings matched
        String[] names = {"E low 78.91Hz", "A 105.33Hz", "D 140.59Hz", "G 187.68Hz", "B 236.45Hz", "high e 315.63Hz"};
        for (int i = 0; i < 6; i++) check("sine " + names[i], tone(strings[i], 0.5, false, 0, 1), strings[i], 5);
        for (int i = 0; i < 6; i++) check("harmonics " + names[i], tone(strings[i], 0.6, true, 0.002, 2 + i), strings[i], 8);
        // Detuned: 30 cents flat / 40 cents sharp must be measured, not snapped
        check("A 30c flat",  tone(105.33 * Math.pow(2, -30/1200.0), 0.6, true, 0.002, 9), 105.33 * Math.pow(2, -30/1200.0), 8);
        check("E low 40c sharp", tone(78.91 * Math.pow(2, 40/1200.0), 0.6, true, 0.002, 10), 78.91 * Math.pow(2, 40/1200.0), 8);
        check("quiet G", tone(187.68, 0.05, true, 0.001, 11), 187.68, 10);
        check("noisy D", tone(140.59, 0.4, true, 0.01, 12), 140.59, 12);

        PitchDetector.Result sil = PitchDetector.detect(new float[N], SR);
        System.out.println((sil == null ? "PASS" : "FAIL") + " silence -> " + (sil == null ? "null" : sil.hz));
        if (sil == null) pass++; else fail++;

        float[] noiseOnly = new float[N]; Random r = new Random(42);
        for (int i = 0; i < N; i++) noiseOnly[i] = (float) ((r.nextDouble() * 2 - 1) * 0.2);
        PitchDetector.Result nr = PitchDetector.detect(noiseOnly, SR);
        System.out.println((nr == null ? "PASS" : "FAIL") + " white noise -> " + (nr == null ? "null" : String.format("%.1f Hz conf %.2f", nr.hz, nr.confidence)));
        if (nr == null) pass++; else fail++;

        // --- Tuning targets and auto-detect: easier tuning, high e 315.63 Hz ---
        expect("high E target is exactly 315.63 Hz", Tuning.FREQS[5] == 315.63);
        expect("B target is exactly 236.45 Hz", Tuning.FREQS[4] == 236.45);
        expect("all strings easier tuning, matched", Tuning.FREQS[0] == 78.91 && Tuning.FREQS[1] == 105.33
                && Tuning.FREQS[2] == 140.59 && Tuning.FREQS[3] == 187.68 && Tuning.FREQS[4] == 236.45
                && Tuning.FREQS[5] == 315.63);
        // Independently: every string is standard x 315.63/329.63 (to the 0.01 Hz rounding),
        // so the whole guitar is the same ~75 cents below standard and matches itself
        double[] standard = {82.41, 110.00, 146.83, 196.00, 246.94, 329.63};
        boolean aligned = true;
        for (int i = 0; i < 6; i++)
            aligned &= Math.abs(Tuning.FREQS[i] - Math.round(standard[i] * 315.63 / 329.63 * 100) / 100.0) < 1e-9
                    && Math.abs(PitchDetector.centsBetween(Tuning.FREQS[i], standard[i] * 315.63 / 329.63)) <= 1;
        expect("all strings = standard x 315.63/329.63", aligned);
        boolean spacing = true;
        for (int i = 0; i < 5; i++)
            spacing &= Math.abs(PitchDetector.centsBetween(Tuning.FREQS[i + 1], Tuning.FREQS[i])
                    - PitchDetector.centsBetween(standard[i + 1], standard[i])) <= 1;
        expect("string spacing unchanged from standard", spacing);
        // No trace of the standard targets or the old 300 Hz low tuning
        boolean noOld = true;
        for (double f : Tuning.FREQS) noOld &= f != 82.41 && f != 329.63 && f != 246.94
                && f != 75.00 && f != 300.00 && f != 224.74;
        expect("standard and old 300 Hz tunings are gone", noOld);
        for (int i = 0; i < 6; i++)
            expect("auto-detect " + names[i] + " at target", Tuning.nearestString(strings[i]) == i);
        expect("auto-detect 315.63 Hz = high e, not B", Tuning.nearestString(315.63) == 5);
        expect("auto-detect 290 Hz = high e (flat)", Tuning.nearestString(290.00) == 5);
        expect("auto-detect 260 Hz = B", Tuning.nearestString(260.00) == 4);
        expect("auto-detect 236.45 Hz = B", Tuning.nearestString(236.45) == 4);
        // Just either side of every neighbouring-string boundary (geometric mean)
        boolean boundaries = true;
        for (int i = 0; i < 5; i++) {
            double mid = Math.sqrt(Tuning.FREQS[i] * Tuning.FREQS[i + 1]);
            boundaries &= Tuning.nearestString(mid * 0.99) == i && Tuning.nearestString(mid * 1.01) == i + 1;
        }
        expect("auto-detect boundaries between all strings", boundaries);
        // A detected synthetic 315.63 Hz guitar-like tone must land on the high e, in tune
        PitchDetector.Result hi = PitchDetector.detect(tone(315.63, 0.6, true, 0.002, 21), SR);
        expect("synthetic 315.63 Hz detected as high e in tune", hi != null
                && Tuning.nearestString(hi.hz) == 5
                && Math.abs(PitchDetector.centsBetween(hi.hz, 315.63)) <= 5);

        // --- In-tune beep gate ---
        InTuneBeepGate g = new InTuneBeepGate();
        expect("no beep on first in-tune reading", !g.update(5, 0, 1000));
        expect("no beep before stable period", !g.update(5, 2, 1200));
        expect("beeps once after 350 ms stable", g.update(5, -2, 1350));
        expect("no continuous beeping", !g.update(5, 0, 1700) && !g.update(5, 0, 2100));
        expect("edge wobble (7c) does not re-arm", !g.update(5, 7, 2200) && !g.update(5, 0, 2300) && !g.update(5, 0, 2700));
        g.update(5, 25, 2800);                       // clearly leaves the green
        expect("re-armed after leaving, needs stability again", !g.update(5, 0, 2900));
        expect("beeps again after leaving + stable", g.update(5, 1, 3250));
        expect("passing through center never beeps", passingThrough());
        InTuneBeepGate g2 = new InTuneBeepGate();
        g2.update(5, 0, 1000);
        expect("string change restarts stability", !g2.update(4, 0, 1400) && g2.update(4, 0, 1750));
        expect("new pluck after gap may beep again", !g2.update(4, 0, 4000) && g2.update(4, 0, 4350));
        g2.reset();
        expect("reset re-arms", !g2.update(0, 0, 5000) && g2.update(0, 0, 5350));
        InTuneBeepGate g3 = new InTuneBeepGate();
        expect("out of tune never beeps", !g3.update(1, 30, 1000) && !g3.update(1, 30, 2000));


        // --- Strings only: whole sounds through detector + StringSoundFilter ---
        double[] aVowel = {730, 1090, 2440};
        for (int i = 0; i < 6; i++)
            expectString("string stream " + names[i], guitar(strings[i]), -1, strings[i], 10);
        expectString("low E, weak phone-mic fundamental",
                guitar(78.91, 1.8, 0.6, 0.002, 1, 0.35, 1.0, false, 0), -1, 78.91, 10);
        expectString("bright string, many harmonics",
                guitar(105.33, 1.8, 0.6, 0.002, 1, 0.6, 1.0, true, 0), -1, 105.33, 10);
        expectString("long-sustaining string (slow decay)",
                guitar(78.91, 2.5, 0.6, 0.002, 1, 1.0, 0.3, false, 0), -1, 78.91, 10);
        expectString("very long sustain (locks once it fades)",
                guitar(78.91, 3.0, 0.6, 0.002, 1, 1.0, 0.08, false, 0), -1, 78.91, 10);
        expectString("quiet G string", guitar(187.68, 1.8, 0.06, 0.001, 2, 1.0, 1.0, false, 0), -1, 187.68, 10);
        expectString("string over white room noise",
                guitar(140.59, 1.8, 0.4, 0.02, 3, 1.0, 1.0, false, 0), -1, 140.59, 25);
        expectString("string over pink room noise",
                mix(guitar(140.59), noiseStream(1.8, true, 17), 0.10), -1, 140.59, 25);
        expectString("string with talking in the background",
                mix(guitar(140.59), voice(120, 1.8, 2, 4, aVowel, 0, 0.32), 1.5), -1, 140.59, 25);
        expectString("detuned B, 80 cents flat",
                guitar(236.45 * Math.pow(2, -80 / 1200.0)), -1, 236.45 * Math.pow(2, -80 / 1200.0), 10);
        expectString("detuned high e, 150 cents sharp",
                guitar(315.63 * Math.pow(2, 150 / 1200.0)), -1, 315.63 * Math.pow(2, 150 / 1200.0), 10);
        expectString("needle follows tuning peg (+60 cents)",
                guitar(187.68, 1.8, 0.6, 0.002, 1, 1.0, 0.7, false, 60), -1,
                187.68 * Math.pow(2, 60 / 1200.0), 15);
        double[] twoStrings = new double[(int) (2.6 * SR)];
        System.arraycopy(guitar(78.91, 1.0, 0.6, 0.002, 1, 1.0, 1.0, false, 0), 0, twoStrings, 0, SR);
        System.arraycopy(guitar(236.45, 1.25, 0.6, 0.002, 1, 1.0, 1.0, false, 0), 0,
                twoStrings, (int) (1.35 * SR), (int) (1.25 * SR));
        expectString("one string, then another", twoStrings, -1, 236.45, 10);
        expectString("tapped B string, B plucked", guitar(236.45), 4, 236.45, 10);

        expectRejected("talking, male pitch", voice(120, 3.0, 2, 4, aVowel, 0, 0.32), -1);
        expectRejected("talking, higher pitch", voice(210, 3.0, 2, 18, new double[]{850, 1200, 2800}, 0, 0.32), -1);
        expectRejected("slow talking, long syllables", voice(120, 3.0, 2, 19, aVowel, 0, 0.5), -1);
        expectRejected("talking while a string is tapped", voice(120, 3.0, 2, 4, aVowel, 0, 0.32), 2);
        expectRejected("singing with vibrato (+/-60 cents)", voice(187.68, 2.5, 1, 5, aVowel, 60, 0), -1);
        expectRejected("singing with small vibrato (+/-25c)", voice(187.68, 2.5, 1, 5, aVowel, 25, 0), -1);
        expectRejected("held straight sung 'a'", voice(187.68, 2.5, 0, 6, aVowel, 0, 0), -1);
        expectRejected("held straight sung 'u'", voice(140.59, 2.5, 0, 7, new double[]{300, 870, 2240}, 0, 0), -1);
        expectRejected("held sung note at high-e pitch", voice(315.63, 2.5, 0, 8, new double[]{850, 1200, 2800}, 0, 0), -1);
        expectRejected("short held sung note", voice(187.68, 0.7, 0, 6, aVowel, 0, 0), -1);
        expectRejected("TV dialogue over music", tv(), -1);
        expectRejected("white noise", noiseStream(1.5, false, 9), -1);
        expectRejected("pink room noise / fan", noiseStream(1.5, true, 10), -1);
        expectRejected("fan with 120 Hz hum", mix(noiseStream(1.5, true, 10), hum(120, 1.5), 1.0), -1);
        expectRejected("60 Hz mains hum", hum(60, 1.5), -1);
        expectRejected("120 Hz hum", hum(120, 1.5), -1);
        expectRejected("knocks and bumps", bumps(), -1);
        double[] whistle = new double[(int) (1.5 * SR)];
        for (int i = 0; i < whistle.length; i++)
            whistle[i] = 0.25 * Math.sin(2 * Math.PI * 236.45 * i / SR);
        expectRejected("steady whistle at B pitch", whistle, -1);
        expectRejected("tapped low E, B string plucked", guitar(236.45), 0);


        // --- Meter lights: red flat / green middle / red sharp ---
        expect("green middle only, in tune (0 cents)",
                MeterLights.activeIndex(0) == 5 && MeterLights.isLit(5, 0)
                && !MeterLights.isLit(4, 0) && !MeterLights.isLit(6, 0));
        expect("green at exactly +/-5 cents",
                MeterLights.isLit(5, -5) && MeterLights.isLit(5, 5));
        expect("no green just outside +/-5 cents",
                !MeterLights.isLit(5, -5.1) && !MeterLights.isLit(5, 5.1)
                && !MeterLights.isLit(5, -40) && !MeterLights.isLit(5, 40));
        expect("far flat: only the flat-edge red",
                MeterLights.activeIndex(-80) == 0 && MeterLights.isLit(0, -80) && !MeterLights.isLit(1, -80));
        expect("far sharp: only the sharp-edge red",
                MeterLights.activeIndex(80) == 10 && MeterLights.isLit(10, 80) && !MeterLights.isLit(9, 80));
        // Tuning up from flat, the reds walk toward the middle, then green
        double[] walk = {-80, -35, -25, -15, -8, 0};
        boolean progressing = true;
        for (int i = 1; i < walk.length; i++)
            progressing &= MeterLights.activeIndex(walk[i]) == MeterLights.activeIndex(walk[i - 1]) + 1;
        expect("lights progress flat edge -> middle -> green", progressing);
        expect("close flat: all five flat reds lit, no green/sharp",
                MeterLights.isLit(0, -8) && MeterLights.isLit(4, -8)
                && !MeterLights.isLit(5, -8) && !MeterLights.isLit(6, -8));
        boolean symmetric = true;
        for (double c = 0; c <= 90; c += 0.5) {
            symmetric &= MeterLights.activeIndex(-c) == 10 - MeterLights.activeIndex(c);
            for (int i = 0; i < 11; i++)
                symmetric &= MeterLights.isLit(i, -c) == MeterLights.isLit(10 - i, c);
        }
        expect("lights exactly symmetric flat/sharp", symmetric);
        boolean oneSide = true;
        for (double c = -90; c <= 90; c += 0.5) {
            boolean flat = false, sharp = false, green = MeterLights.isLit(5, c);
            for (int i = 0; i < 5; i++) flat |= MeterLights.isLit(i, c);
            for (int i = 6; i < 11; i++) sharp |= MeterLights.isLit(i, c);
            oneSide &= !(flat && sharp) && green == (Math.abs(c) <= 5) && (green || flat || sharp);
        }
        expect("never both sides; green iff within 5 cents", oneSide);

        // --- Stereo reference tone: wide, balanced, exact pitch in both ears ---
        for (int i = 0; i < 6; i++) {
            short[] pcm = ReferenceTone.renderStereo(strings[i], SR);
            double sl = 0, sr = 0, sd = 0, sc = 0; int peak = 0;
            for (int j = 0; j < SR; j++) {
                double l = pcm[2 * j], rr = pcm[2 * j + 1];
                sl += l * l; sr += rr * rr; sd += (l - rr) * (l - rr); sc += l * rr;
            }
            for (short v : pcm) peak = Math.max(peak, Math.abs(v));
            float[] wl = new float[N], wr = new float[N];
            for (int j = 0; j < N; j++) {
                wl[j] = pcm[2 * (SR / 5 + j)] / 32768f;
                wr[j] = pcm[2 * (SR / 5 + j) + 1] / 32768f;
            }
            PitchDetector.Result L = PitchDetector.detect(wl, SR);
            PitchDetector.Result R = PitchDetector.detect(wr, SR);
            double corr = sc / Math.sqrt(sl * sr);
            boolean ok = pcm.length == 2 * Math.round(ReferenceTone.SECONDS * SR)
                    && peak <= 27000 && peak > 20000
                    && Math.sqrt(sl / sr) > 0.85 && Math.sqrt(sl / sr) < 1.18   // balanced
                    && corr < 0.90 && Math.sqrt(sd) / ((Math.sqrt(sl) + Math.sqrt(sr)) / 2) > 0.4  // really stereo
                    && L != null && R != null
                    && Math.abs(PitchDetector.centsBetween(L.hz, strings[i])) <= 3
                    && Math.abs(PitchDetector.centsBetween(R.hz, strings[i])) <= 3;
            System.out.printf("%s stereo tone %-14s corr=%.2f L/R=%.2f L=%+.1fc R=%+.1fc%n",
                    ok ? "PASS" : "FAIL", names[i], corr, Math.sqrt(sl / sr),
                    L == null ? 999 : PitchDetector.centsBetween(L.hz, strings[i]),
                    R == null ? 999 : PitchDetector.centsBetween(R.hz, strings[i]));
            if (ok) pass++; else fail++;
        }

        // --- v2.0 screen logic (TunerUi) ---
        expect("headstock buttons left D3 A2 E2, right G3 B3 E4",
                java.util.Arrays.equals(TunerUi.LEFT_BUTTONS, new int[]{2,1,0})
                && java.util.Arrays.equals(TunerUi.RIGHT_BUTTONS, new int[]{3,4,5}));
        boolean notesOk = true;
        for (int i = 0; i < 6; i++)
            notesOk &= TunerUi.noteName(TunerUi.STRING_MIDI[i]).equals(TunerUi.STRING_NOTES[i]);
        expect("string note+octave labels match their MIDI notes", notesOk);
        expect("meter angle: centre 0, ends +/-88, clamped past the arc",
                TunerUi.angleForCents(0) == 0 && TunerUi.angleForCents(-50) == -88
                && TunerUi.angleForCents(50) == 88 && TunerUi.angleForCents(-300) == -88
                && TunerUi.angleForCents(300) == 88);
        boolean mono = true;
        for (double c = -50; c < 50; c += 0.5) mono &= TunerUi.angleForCents(c + 0.5) > TunerUi.angleForCents(c);
        expect("needle angle strictly increases flat -> sharp", mono);
        boolean lightsOk = TunerUi.LIGHT_CENTS.length == MeterLights.COUNT
                && TunerUi.LIGHT_CENTS[MeterLights.CENTER] == 0;
        for (int i = 0; i < 11; i++)
            lightsOk &= TunerUi.LIGHT_CENTS[i] == -TunerUi.LIGHT_CENTS[10 - i]
                    && Math.abs(TunerUi.LIGHT_CENTS[i]) < 50
                    && (i == 0 || TunerUi.LIGHT_CENTS[i] > TunerUi.LIGHT_CENTS[i - 1]);
        expect("arc lights symmetric, ordered, green dead centre", lightsOk);
        expect("chromatic: 440 Hz = A4, 82.41 = E2, 261.63 = C4",
                TunerUi.noteName(TunerUi.nearestMidi(440)).equals("A4")
                && TunerUi.noteName(TunerUi.nearestMidi(82.41)).equals("E2")
                && TunerUi.noteName(TunerUi.nearestMidi(261.63)).equals("C4"));
        boolean chromOk = true;
        for (int m = 36; m <= 70; m++)
            chromOk &= TunerUi.nearestMidi(TunerUi.midiHz(m)) == m
                    && Math.abs(PitchDetector.centsBetween(TunerUi.midiHz(m + 1), TunerUi.midiHz(m)) - 100) < 0.001;
        expect("chromatic notes round-trip, 100 cents a semitone", chromOk);
        expect("Roger's 315.63 high E is ~75 cents under standard E4 (chromatic is A440)",
                Math.abs(PitchDetector.centsBetween(315.63, TunerUi.midiHz(64)) + 75.2) < 1.0);
        // Galaxy S23 FE content area is about 814 design units tall.
        float hb = 814f - 86f - 44f;
        float gap = TunerUi.rowY(TunerUi.HEAD_TOP, hb, 1) - TunerUi.rowY(TunerUi.HEAD_TOP, hb, 0);
        expect("layout: buttons never touch each other or the edges (Galaxy height)",
                gap > TunerUi.BUTTON_R + TunerUi.BUTTON_R_ACTIVE
                && TunerUi.BUTTON_X - TunerUi.BUTTON_R_ACTIVE - 7 > 0
                && TunerUi.BUTTON_X + TunerUi.BUTTON_R_ACTIVE < 200 - 65);
        expect("layout: meter fits the width, headstock below the readout, tone pill clear",
                TunerUi.METER_R < 200 && TunerUi.METER_CY + 70 < TunerUi.HEAD_TOP
                && 814f - 86f < 814f - 70f && TunerUi.METER_CY - TunerUi.METER_R > 160);


        // --- Chord gate: the 9 chart chords at his flat tuning, once each ---
        Object[][] chart = {
            {"C major", new int[]{-1, 3, 2, 0, 1, 0}},
            {"A major", new int[]{-1, 0, 2, 2, 2, 0}},
            {"A minor", new int[]{-1, 0, 2, 2, 1, 0}},
            {"D major", new int[]{-1, -1, 0, 2, 3, 2}},
            {"D minor", new int[]{-1, -1, 0, 2, 3, 1}},
            {"E major", new int[]{0, 2, 2, 1, 0, 0}},
            {"E minor", new int[]{0, 2, 2, 0, 0, 0}},
            {"G major", new int[]{3, 2, 0, 0, 0, 3}},
            {"F major", new int[]{1, 3, 3, 2, 1, 1}},
        };
        for (Object[] c : chart)
            expectChord("strummed " + c[0], strum((int[]) c[1], 0.35, 1.0), (String) c[0]);
        for (Object[] c : chart)
            expectChord("quiet strum " + c[0], strum((int[]) c[1], 0.12, 1.0), (String) c[0]);
        expectChord("slow-decay A minor", strum(new int[]{-1, 0, 2, 2, 1, 0}, 0.35, 0.45), "A minor");
        expectChord("A minor then C major",
                concat(strum(new int[]{-1, 0, 2, 2, 1, 0}, 0.35, 1.0),
                       strum(new int[]{-1, 3, 2, 0, 1, 0}, 0.35, 1.0)),
                "A minor", "C major");

        // --- Chord gate: voice, TV, noise, silence, one string -> nothing ---
        // (v2.1 named chords from Roger's talking; these must stay silent.)
        expectChord("talking, male pitch", voice(120, 3.0, 2, 4, aVowel, 0, 0.32));
        expectChord("talking loud, close to phone",
                mix(voice(120, 3.0, 2, 4, aVowel, 0, 0.32),
                    voice(120, 3.0, 2, 4, aVowel, 0, 0.32), 1.0));
        expectChord("talking, higher pitch",
                voice(210, 3.0, 2, 18, new double[]{850, 1200, 2800}, 0, 0.32));
        expectChord("slow talking, long syllables", voice(120, 3.0, 2, 19, aVowel, 0, 0.5));
        expectChord("talking, low 90 Hz voice", voice(90, 3.0, 2, 20, aVowel, 0, 0.32));
        expectChord("held straight sung 'a'", voice(187.68, 2.5, 0, 6, aVowel, 0, 0));
        expectChord("held straight sung 'u'",
                voice(140.59, 2.5, 0, 7, new double[]{300, 870, 2240}, 0, 0));
        expectChord("held sung low note", voice(98, 2.5, 0, 21, aVowel, 0, 0));
        expectChord("singing with vibrato", voice(187.68, 2.5, 1, 5, aVowel, 60, 0));
        expectChord("TV dialogue over music", tv());
        expectChord("white noise", noiseStream(1.5, false, 9));
        expectChord("pink room noise / fan", noiseStream(1.5, true, 10));
        expectChord("knocks and bumps", bumps());
        expectChord("silence", new double[SR]);
        expectChord("single plucked A string", guitar(105.33));
        expectChord("single plucked high e string", guitar(315.63));
        expectChord("fan with 120 Hz hum",
                mix(noiseStream(1.5, true, 10), hum(120, 1.5), 1.0));
        expectChord("talking, pause, then A minor strum",
                concat(voice(120, 1.6, 2, 4, aVowel, 0, 0.32), new double[SR / 2],
                       strum(new int[]{-1, 0, 2, 2, 1, 0}, 0.35, 1.0)),
                "A minor");

        // --- Capo mode (v2.3): Off/1/2/3/4, shape naming, shifted targets ---
        expect("capo labels Off/1/2/3/4 and clamping",
                Tuning.capoLabel(0).equals("Off") && Tuning.capoLabel(1).equals("1")
                && Tuning.capoLabel(4).equals("4") && Tuning.clampCapo(-2) == 0
                && Tuning.clampCapo(9) == 4 && Tuning.MAX_CAPO == 4);
        boolean capoOffExact = true;
        for (int i = 0; i < 6; i++) capoOffExact &= Tuning.freq(i, 0) == Tuning.FREQS[i];
        expect("capo Off targets are exactly the original targets", capoOffExact);
        boolean capoShift = true;
        for (int capo = 1; capo <= 4; capo++)
            for (int i = 0; i < 6; i++)
                capoShift &= Math.abs(PitchDetector.centsBetween(
                        Tuning.freq(i, capo), Tuning.FREQS[i]) - capo * 100) < 0.001;
        expect("capo N target = lowered target + N semitones, all strings", capoShift);
        boolean capoNearest = true;
        for (int capo = 1; capo <= 4; capo++)
            for (int i = 0; i < 6; i++)
                capoNearest &= Tuning.nearestString(Tuning.freq(i, capo), capo) == i;
        expect("auto-detect finds each string at its capo target, capo 1-4", capoNearest);

        // The shape held is announced at every capo fret Roger asked for.
        int[] amShape = {-1, 0, 2, 2, 1, 0};
        int[] cShape = {-1, 3, 2, 0, 1, 0};
        int[] gShape = {3, 2, 0, 0, 0, 3};
        for (int capo = 1; capo <= 4; capo++) {
            expectChordCapo("A minor shape, capo " + capo, strum(amShape, 0.35, 1.0, capo), capo, "A minor");
            expectChordCapo("C major shape, capo " + capo, strum(cShape, 0.35, 1.0, capo), capo, "C major");
            expectChordCapo("G major shape, capo " + capo, strum(gShape, 0.35, 1.0, capo), capo, "G major");
        }
        // Joe's song at capo 2: shapes announced, not sounding pitches.
        expectChordCapo("Joe Am-F-Dm-G shapes, capo 2",
                concat(strum(amShape, 0.35, 1.0, 2),
                       strum(new int[]{1, 3, 3, 2, 1, 1}, 0.35, 1.0, 2),
                       strum(new int[]{-1, -1, 0, 2, 3, 1}, 0.35, 1.0, 2),
                       strum(gShape, 0.35, 1.0, 2)),
                2, "A minor", "F major", "D minor", "G major");
        // Capo Off is unchanged: the same capo-2 sounding Am is named by
        // its sounding pitch (B minor) when no capo is set, and setting
        // capo 2 with no capo on the guitar shifts the name down (G minor).
        expectChordCapo("Am sounding at capo 2, capo Off set",
                strum(amShape, 0.35, 1.0, 2), 0, "B minor");
        expectChordCapo("Am shape no capo, capo 2 set",
                strum(amShape, 0.35, 1.0, 0), 2, "G minor");
        // Voice/noise rejection still holds with a capo set.
        expectChordCapo("talking, capo 2 set", voice(120, 3.0, 2, 4, aVowel, 0, 0.32), 2);
        expectChordCapo("white noise, capo 4 set", noiseStream(1.5, false, 9), 4);
        expectChordCapo("silence, capo 3 set", new double[SR], 3);
        expectChordCapo("single capoed A string, capo 2 set",
                guitar(Tuning.freq(1, 2)), 2);
        // Single-string tuner with capo: believed at the shifted target,
        // and the old ceiling no longer rejects a capo-4 high e.
        expectString("high e at capo 4 target, tapped",
                guitar(Tuning.freq(5, 4)), 5, 4, Tuning.freq(5, 4), 10);
        expectString("A string at capo 2 target, auto",
                guitar(Tuning.freq(1, 2)), -1, 2, Tuning.freq(1, 2), 10);
        expectString("low E at capo 1 target, auto",
                guitar(Tuning.freq(0, 1)), -1, 1, Tuning.freq(0, 1), 10);
        expectRejected("talking, capo 2 set (tuner)",
                voice(120, 3.0, 2, 4, aVowel, 0, 0.32), -1, 2);
        expectRejected("capo 4 high e with capo Off set (tuner)",
                guitar(Tuning.freq(5, 4)), 5, 0);

        // --- v2.5 bug-inspection targeted tests ---
        // Changing capo mid-proof drops the proof: no wrong name slips out.
        expectChordAction("capo changed mid-proof, no name",
                strum(amShape, 0.35, 1.0, 2), 2, 500, gate2 -> gate2.setCapo(0));
        // Re-picking the same capo mid-proof must not drop a good proof.
        expectChordAction("same capo re-picked mid-proof",
                strum(amShape, 0.35, 1.0, 2), 2, 500, gate2 -> gate2.setCapo(2), "A minor");
        // Reset mid-proof (own voice/beep pause) silences that strum.
        expectChordAction("gate reset mid-proof, no name",
                strum(amShape, 0.35, 1.0, 0), 0, 500, gate2 -> gate2.reset());
        // Rapid capo toggling in the quiet before a strum, ending on 2.
        expectChordAction("rapid capo toggles then Am capo 2",
                strum(amShape, 0.35, 1.0, 2), 0, 100,
                gate2 -> { gate2.setCapo(1); gate2.setCapo(3); gate2.setCapo(4); gate2.setCapo(2); },
                "A minor");
        // Long silence first: onset history prunes, chord still proves.
        expectChord("3s silence then A minor",
                concat(new double[3 * SR], strum(amShape, 0.35, 1.0, 0)), "A minor");
        // Same chord strummed twice: gate returns both (the 8s speech
        // guard is app-level, the banner may repeat).
        expectChord("A minor twice in a row",
                concat(strum(amShape, 0.35, 1.0, 0), strum(amShape, 0.35, 1.0, 0)),
                "A minor", "A minor");

        // --- Standard tuning mode (v2.6): A440 for other players ---
        double[] std = Tuning.STANDARD_FREQS;
        String[] stdNames = {"E low 82.41Hz", "A 110.00Hz", "D 146.83Hz",
                             "G 196.00Hz", "B 246.94Hz", "high e 329.63Hz"};
        boolean stdExact = true;
        int[] stdMidi = {40, 45, 50, 55, 59, 64};
        for (int i = 0; i < 6; i++)
            stdExact &= Math.abs(PitchDetector.centsBetween(
                    std[i], 440 * Math.pow(2, (stdMidi[i] - 69) / 12.0))) < 0.01;
        expect("standard targets are exact A440 E A D G B e", stdExact);
        boolean stdFreq = true, loweredUnchanged = true;
        for (int i = 0; i < 6; i++) {
            stdFreq &= Tuning.freq(i, 0, true) == std[i];
            loweredUnchanged &= Tuning.freq(i, 0, false) == Tuning.FREQS[i]
                    && Tuning.freq(i, 0) == Tuning.FREQS[i];
        }
        expect("standard freq(i,0) = A440 target, all strings", stdFreq);
        expect("lowered mode targets unchanged by v2.6", loweredUnchanged);
        boolean stdCapo = true, stdNearest = true;
        for (int capo = 0; capo <= 4; capo++)
            for (int i = 0; i < 6; i++) {
                stdCapo &= Math.abs(PitchDetector.centsBetween(
                        Tuning.freq(i, capo, true), std[i]) - capo * 100) < 0.001;
                stdNearest &= Tuning.nearestString(Tuning.freq(i, capo, true), capo, true) == i;
            }
        expect("standard capo N target = A440 target + N semitones", stdCapo);
        expect("standard auto-detect finds each string, capo 0-4", stdNearest);
        expect("standard 329.63 Hz = high e, 246.94 = B",
                Tuning.nearestString(329.63, 0, true) == 5
                && Tuning.nearestString(246.94, 0, true) == 4);
        // Single strings at A440 believed in standard mode, incl. capo 4 high e (~415 Hz).
        for (int i = 0; i < 6; i++)
            expectStringMode("standard string stream " + stdNames[i],
                    guitar(std[i]), -1, 0, true, std[i], 10);
        expectStringMode("standard high e tapped", guitar(std[5]), 5, 0, true, std[5], 10);
        expectStringMode("standard high e at capo 4 target, tapped",
                guitar(Tuning.freq(5, 4, true)), 5, 4, true, Tuning.freq(5, 4, true), 10);
        expectStringMode("standard A string at capo 2 target, auto",
                guitar(Tuning.freq(1, 2, true)), -1, 2, true, Tuning.freq(1, 2, true), 10);
        // Voice/noise rejection in standard mode (tuner).
        expectRejectedMode("talking, standard mode (tuner)",
                voice(120, 3.0, 2, 4, aVowel, 0, 0.32), -1, 0, true);
        expectRejectedMode("white noise, standard mode (tuner)",
                noiseStream(1.5, false, 9), -1, 0, true);
        expectRejectedMode("held sung note, standard mode (tuner)",
                voice(196.00, 2.5, 0, 6, aVowel, 0, 0), -1, 0, true);
        // The 9 chart chords at A440 named correctly in standard mode.
        for (Object[] c : chart)
            expectChordMode("standard strummed " + c[0],
                    strum((int[]) c[1], 0.35, 1.0, 0, true), 0, true, (String) c[0]);
        expectChordMode("standard quiet A minor",
                strum(amShape, 0.12, 1.0, 0, true), 0, true, "A minor");
        // Capo shape naming still works in standard mode.
        for (int capo = 1; capo <= 4; capo++)
            expectChordMode("standard A minor shape, capo " + capo,
                    strum(amShape, 0.35, 1.0, capo, true), capo, true, "A minor");
        expectChordMode("standard Joe Am-F-Dm-G shapes, capo 2",
                concat(strum(amShape, 0.35, 1.0, 2, true),
                       strum(new int[]{1, 3, 3, 2, 1, 1}, 0.35, 1.0, 2, true),
                       strum(new int[]{-1, -1, 0, 2, 3, 1}, 0.35, 1.0, 2, true),
                       strum(gShape, 0.35, 1.0, 2, true)),
                2, true, "A minor", "F major", "D minor", "G major");
        // Voice/noise/silence/single-string rejection in standard mode (chords).
        expectChordMode("talking, standard mode (chords)",
                voice(120, 3.0, 2, 4, aVowel, 0, 0.32), 0, true);
        expectChordMode("talking loud, standard mode (chords)",
                mix(voice(120, 3.0, 2, 4, aVowel, 0, 0.32),
                    voice(120, 3.0, 2, 4, aVowel, 0, 0.32), 1.0), 0, true);
        expectChordMode("TV dialogue, standard mode (chords)", tv(), 0, true);
        expectChordMode("white noise, standard mode (chords)", noiseStream(1.5, false, 9), 0, true);
        expectChordMode("silence, standard mode (chords)", new double[SR], 0, true);
        expectChordMode("single standard A string (chords)", guitar(110.00), 0, true);
        expectChordMode("single standard high e string (chords)", guitar(std[5]), 0, true);
        // Switching tuning mid-proof drops the proof; re-picking same keeps it.
        expectChordActionStd("tuning switched mid-proof, no name",
                strum(amShape, 0.35, 1.0, 0, true), 0, true, 500,
                gate2 -> gate2.setStandard(false));
        expectChordActionStd("same tuning re-picked mid-proof",
                strum(amShape, 0.35, 1.0, 0, true), 0, true, 500,
                gate2 -> gate2.setStandard(true), "A minor");


        // --- v2.7 defaults: standard first for new users, upgrades keep theirs ---
        expect("fresh install defaults to standard A440",
                Tuning.resolveStandardTuning(false, false, false));
        expect("upgrade, no saved choice, keeps Roger's easier tuning",
                !Tuning.resolveStandardTuning(false, false, true));
        expect("upgrade with saved standard stays standard",
                Tuning.resolveStandardTuning(true, true, true));
        expect("upgrade with saved easier tuning stays easier (Roger's own)",
                !Tuning.resolveStandardTuning(true, false, true));
        expect("new user who switched to easier tuning keeps it",
                !Tuning.resolveStandardTuning(true, false, false));
        expect("new user who kept standard keeps it",
                Tuning.resolveStandardTuning(true, true, false));

        // --- Steel/nylon strings (v2.7): nylon chords named, voice still out ---
        for (Object[] c : chart)
            expectChordNylon("nylon standard strummed " + c[0],
                    strumNylon((int[]) c[1], 0.35, 0, true), 0, true, (String) c[0]);
        expectChordNylon("nylon quiet A minor, standard",
                strumNylon(amShape, 0.12, 0, true), 0, true, "A minor");
        expectChordNylon("nylon A minor shape, capo 2, standard",
                strumNylon(amShape, 0.35, 2, true), 2, true, "A minor");
        expectChordNylon("nylon Joe Am-F-Dm-G shapes, capo 2, standard",
                concat(strumNylon(amShape, 0.35, 2, true),
                       strumNylon(new int[]{1, 3, 3, 2, 1, 1}, 0.35, 2, true),
                       strumNylon(new int[]{-1, -1, 0, 2, 3, 1}, 0.35, 2, true),
                       strumNylon(gShape, 0.35, 2, true)),
                2, true, "A minor", "F major", "D minor", "G major");
        expectChordNylon("nylon A minor at Roger's easier tuning",
                strumNylon(amShape, 0.35, 0, false), 0, false, "A minor");
        // Voice/noise/silence/single-string rejection in nylon mode.
        expectChordNylon("talking, nylon mode (chords)",
                voice(120, 3.0, 2, 4, aVowel, 0, 0.32), 0, true);
        expectChordNylon("talking loud, nylon mode (chords)",
                mix(voice(120, 3.0, 2, 4, aVowel, 0, 0.32),
                    voice(120, 3.0, 2, 4, aVowel, 0, 0.32), 1.0), 0, true);
        expectChordNylon("TV dialogue, nylon mode (chords)", tv(), 0, true);
        expectChordNylon("white noise, nylon mode (chords)", noiseStream(1.5, false, 9), 0, true);
        expectChordNylon("pink noise, nylon mode (chords)", noiseStream(1.5, true, 10), 0, true);
        expectChordNylon("silence, nylon mode (chords)", new double[SR], 0, true);
        expectChordNylon("single nylon A string (chords)",
                nylonString(110.00, 1.8, 0.5, 41), 0, true);
        expectChordNylon("single nylon high e string (chords)",
                nylonString(std[5], 1.8, 0.5, 42), 0, true);
        expectChordNylon("held sung note, nylon mode (chords)",
                voice(196.00, 2.5, 0, 6, aVowel, 0, 0), 0, true);
        // Nylon single strings believed by the tuner; voice still rejected.
        Stream nylonA = runStreamNylon(nylonString(110.00, 1.8, 0.5, 43), -1, 0, true);
        expect("nylon A string believed, standard (tuner)",
                nylonA.shown >= 10
                && Math.abs(PitchDetector.centsBetween(nylonA.lastHz, 110.00)) <= 10);
        Stream nylonE = runStreamNylon(nylonString(std[5], 1.8, 0.5, 44), 5, 0, true);
        expect("nylon high e string believed, tapped (tuner)",
                nylonE.shown >= 10
                && Math.abs(PitchDetector.centsBetween(nylonE.lastHz, std[5])) <= 10);
        Stream nylonLowE = runStreamNylon(nylonString(std[0], 1.8, 0.5, 45), -1, 0, true);
        expect("nylon low E string believed, standard (tuner)",
                nylonLowE.shown >= 10
                && Math.abs(PitchDetector.centsBetween(nylonLowE.lastHz, std[0])) <= 10);
        expect("talking rejected, nylon mode (tuner)",
                runStreamNylon(voice(120, 3.0, 2, 4, aVowel, 0, 0.32), -1, 0, true).shown == 0);
        expect("white noise rejected, nylon mode (tuner)",
                runStreamNylon(noiseStream(1.5, false, 9), -1, 0, true).shown == 0);
        expect("held sung note rejected, nylon mode (tuner)",
                runStreamNylon(voice(196.00, 2.5, 0, 6, aVowel, 0, 0), -1, 0, true).shown == 0);
        // Switching steel/nylon mid-proof drops the proof; same choice keeps it.
        expectChordActionStd("strings switched mid-proof, no name",
                strum(amShape, 0.35, 1.0, 0, true), 0, true, 500,
                gate2 -> gate2.setNylon(true));
        expectChordActionStd("same strings re-picked mid-proof",
                strum(amShape, 0.35, 1.0, 0, true), 0, true, 500,
                gate2 -> gate2.setNylon(false), "A minor");

        System.out.printf("%n%d passed, %d failed%n", pass, fail);
        if (fail > 0) System.exit(1);
    }
}
