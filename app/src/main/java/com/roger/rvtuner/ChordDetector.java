/*
 * RVTuner - a guitar tuner that talks. Made by Roger Vixama.
 * Sponsored by Primeflex Services LLC.
 *
 * Copyright (C) 2026 Roger Vixama
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, version 3 of the License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.roger.rvtuner;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * Names a strummed full chord from the microphone signal.
 *
 * Single frame (detect): Hann-window FFT -> pitch-class (chroma) energy,
 * corrected for Roger's lowered tuning (about 75 cents flat, so measured
 * pitches are shifted up 0.75 semitone before naming), matched against
 * major/minor triad templates for all 12 roots. On top of the template
 * score a frame must also show all three chord tones among the low
 * fundamentals (65-500 Hz, where the strings themselves sound) and must
 * not be bright/broadband like consonants or hiss. A lone voice fails the
 * low-fundamental check: its harmonics spell root+fifth (and only weakly
 * the third), while a strummed chord has real strings on all three tones.
 *
 * But one frame is never believed (that was v2.1's bug: Roger's voice
 * named chords with the strings still). Gate wraps detect() in the same
 * kind of proof StringSoundFilter demands of a single string:
 *
 *  1. A clear strum onset: the level must jump suddenly from relative
 *     quiet. Sound that is already going (talking, TV) never arms it.
 *  2. Sustained harmonic proof for ~680 ms after the onset: the same
 *     chord named in at least 3/4 of frames, no gaps, good average score.
 *     Speech syllables slide in pitch, stop, and restart, so they never
 *     hold one chord name that long.
 *  3. A strum's envelope: loud at the attack, then steadily fading, and
 *     no second onset (next syllable) during the proof. A held voice or
 *     TV music stays level; talking re-attacks every syllable, which
 *     restarts the proof from zero each time.
 *
 * Only then is a chord returned, once per strum. Silence, talking, TV,
 * noise and single plucked strings return nothing.
 *
 * Capo (v2.3): when Roger sets the capo fret (1-4), that many semitones
 * are subtracted before naming, so the app announces the SHAPE he holds
 * — an A-minor shape with capo 1 or 2 is "A minor", not "A# minor" /
 * "B minor". Capo Off names the sounding chord, exactly as v2.2 did.
 *
 * Standard tuning (v2.6): in standard A440 mode there is no 75-cent
 * correction — measured pitches are named as they sound (minus capo).
 * Roger's lowered tuning keeps the correction.
 *
 * Steel / nylon strings (v2.7, Roger's ask Dec 23, 2026): Roger's guitar
 * is steel; classical players use nylon. Nylon is quieter, warmer (far
 * less energy high up) and fades faster, so nylon mode lowers the level
 * bars a little, allows a faster-fading envelope, and is STRICTER about
 * brightness — a warm nylon strum has almost nothing above 3.5 kHz,
 * while consonants and hiss do. The proof itself (onset, ~680 ms of the
 * same name, no re-attack) is unchanged, so talking/TV/noise stay silent
 * in both modes. Default is steel.
 */
public final class ChordDetector {

    public static final class Result {
        public final String name;      // e.g. "A minor"
        public final double score;     // 0..1, higher is surer
        public final double rms;       // window level
        public final double highFreqRatio; // energy above 3.5 kHz / total
        Result(String name, double score, double rms, double highFreqRatio) {
            this.name = name; this.score = score;
            this.rms = rms; this.highFreqRatio = highFreqRatio;
        }
    }

    private static final String[] ROOTS =
            {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};
    // Roger's guitar sits ~75 cents under standard: add it back so the
    // chord is named by the shape he is holding. Standard mode adds 0.
    private static final double TUNING_SHIFT_SEMITONES = Tuning.LOWERED_SHIFT_SEMITONES;

    // Single-frame bars (v2.2, raised from v2.1's rms 0.012 / score 0.52).
    static final double MIN_RMS = 0.020;
    static final double MIN_SCORE = 0.56;
    static final double MIN_MARGIN = 0.05;
    static final double MAX_HIGH_FREQ_RATIO = 0.20;
    static final double LOW_FUND_MAX_HZ = 500.0;   // string fundamentals live here
    static final double LOW_TONE_SHARE = 0.16;     // each triad tone, vs strongest low tone
    // Nylon (v2.7): quieter and warmer. Lower level/score bars so a soft
    // classical strum is heard, stricter brightness so voice stays out.
    static final double NYLON_MIN_RMS = 0.014;
    static final double NYLON_MIN_SCORE = 0.54;
    static final double NYLON_MAX_HIGH_FREQ_RATIO = 0.14;
    static final double NYLON_LOW_TONE_SHARE = 0.14;
    // Nylon fundamentals beat against each other, so a chord tone can
    // nearly cancel in the chroma for a frame or two (measured 0.02 of
    // max on a synthetic G): the weakest-tone penalty starts far lower.
    // The separate low-fundamental check below still guards against a
    // voice, whose third is weak there too.
    static final double NYLON_WEAKEST_SHARE = 0.015;

    private ChordDetector() {}

    /** samples: mono floats in [-1,1], length a power of two >= 2048. */
    public static Result detect(float[] samples, int sampleRate) {
        return detect(samples, sampleRate, 0, false);
    }

    /**
     * As detect(), but naming the shape held with a capo on fret
     * {@code capo} (0 = Off): the sounding pitch classes are shifted
     * down by the capo before the template match.
     */
    public static Result detect(float[] samples, int sampleRate, int capo) {
        return detect(samples, sampleRate, capo, false);
    }

    /**
     * As detect(), in standard A440 when {@code standard} is true: no
     * 75-cent lowered-tuning correction is applied.
     */
    public static Result detect(float[] samples, int sampleRate, int capo, boolean standard) {
        return detect(samples, sampleRate, capo, standard, false);
    }

    /**
     * As detect(), for nylon (classical) strings when {@code nylon} is
     * true: softer level bars, stricter brightness (see class comment).
     */
    public static Result detect(float[] samples, int sampleRate, int capo, boolean standard,
                                boolean nylon) {
        capo = Tuning.clampCapo(capo);
        int n = samples.length;
        double rms = 0;
        for (float s : samples) rms += (double) s * s;
        rms = Math.sqrt(rms / n);
        if (rms < (nylon ? NYLON_MIN_RMS : MIN_RMS)) return null;  // too quiet: room noise

        double[] re = new double[n], im = new double[n];
        for (int i = 0; i < n; i++) {
            double hann = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (n - 1));
            re[i] = samples[i] * hann;
        }
        fft(re, im);

        double binHz = (double) sampleRate / n;
        int lo = Math.max(1, (int) Math.round(65 / binHz));
        int hi = Math.min(n / 2 - 2, (int) Math.round(2000 / binHz));
        int hiAll = Math.min(n / 2 - 1, (int) Math.round(6000 / binHz));
        int hiBin = (int) Math.round(3500 / binHz);
        // Peak bins only: summing every bin lets the noise floor fill all
        // twelve pitch classes and drowns the chord tones.
        double[] mag = new double[hiAll + 2];
        double peakMax = 0, totalE = 0, highE = 0;
        for (int k = lo; k <= hiAll; k++) {
            mag[k] = Math.hypot(re[k], im[k]);
            if (k <= hi + 1) peakMax = Math.max(peakMax, mag[k]);
            totalE += mag[k] * mag[k];
            if (k >= hiBin) highE += mag[k] * mag[k];
        }
        double highFreqRatio = totalE > 0 ? highE / totalE : 1.0;
        if (highFreqRatio > (nylon ? NYLON_MAX_HIGH_FREQ_RATIO : MAX_HIGH_FREQ_RATIO))
            return null;  // hiss/consonants/noise (nylon is warmer: stricter)

        double[] chroma = new double[12];
        double[] lowChroma = new double[12];   // fundamentals only, <= 500 Hz
        for (int k = lo + 1; k <= hi; k++) {
            if (mag[k] < mag[k - 1] || mag[k] < mag[k + 1]) continue;   // not a peak
            if (mag[k] < 0.045 * peakMax) continue;                     // noise floor
            // Parabolic interpolation: at low frequencies one FFT bin is
            // wider than a semitone, and the +75-cent tuning correction
            // would push bin-rounded low notes into the next pitch class
            // (an F barre read as F#). Interpolate the true peak first.
            double a = mag[k - 1], b = mag[k], c = mag[k + 1];
            double denom = a - 2 * b + c;
            double delta = denom != 0 ? 0.5 * (a - c) / denom : 0;
            if (delta < -1) delta = -1; else if (delta > 1) delta = 1;
            double freq = (k + delta) * binHz;
            double w = Math.pow(mag[k] / peakMax, 1.4) / (1.0 + freq / 1100.0);
            double midi = 69 + 12 * (Math.log(freq / 440.0) / Math.log(2))
                    + (standard ? 0 : TUNING_SHIFT_SEMITONES) - capo;   // name the shape, not the capo pitch
            int pc = ((int) Math.round(midi)) % 12;
            if (pc < 0) pc += 12;
            chroma[pc] += w;
            if (freq <= LOW_FUND_MAX_HZ) lowChroma[pc] += w;
        }

        double total = 0, max = 0, lowMax = 0;
        for (double c : chroma) { total += c; max = Math.max(max, c); }
        for (double c : lowChroma) lowMax = Math.max(lowMax, c);
        if (total <= 0 || max <= 0 || lowMax <= 0) return null;
        int strong = 0;
        for (double c : chroma) if (c > 0.22 * max) strong++;
        if (strong < 3) return null;                  // one string, not a chord

        String bestName = null;
        double best = -1, second = -1;
        int bestRoot = -1, bestThird = -1, bestFifth = -1;
        for (int root = 0; root < 12; root++) {
            for (int minor = 0; minor <= 1; minor++) {
                int third = (root + (minor == 1 ? 3 : 4)) % 12;
                int fifth = (root + 7) % 12;
                double inChord = chroma[root] * 1.15 + chroma[third] + chroma[fifth] * 0.9;
                double score = inChord / total;
                // All three chord tones should actually be sounding.
                double weakest = Math.min(chroma[root],
                        Math.min(chroma[third], chroma[fifth]));
                if (weakest < (nylon ? NYLON_WEAKEST_SHARE : 0.16) * max) score *= 0.55;
                if (score > best) {
                    second = best; best = score;
                    bestName = ROOTS[root] + (minor == 1 ? " minor" : " major");
                    bestRoot = root; bestThird = third; bestFifth = fifth;
                } else if (score > second) { second = score; }
            }
        }
        // Need a clear winner that explains most of the energy. Harmonics
        // (octaves/fifths of chord tones) keep a real strum below 1.0.
        if (bestName == null || best < (nylon ? NYLON_MIN_SCORE : MIN_SCORE)
                || best - second < MIN_MARGIN) return null;
        // All three tones must be present as low fundamentals, where real
        // strings sound. A voice's harmonic series only fakes this weakly.
        double toneShare = nylon ? NYLON_LOW_TONE_SHARE : LOW_TONE_SHARE;
        if (lowChroma[bestRoot] < toneShare * lowMax
                || lowChroma[bestThird] < toneShare * lowMax
                || lowChroma[bestFifth] < toneShare * lowMax) return null;
        return new Result(bestName, Math.min(1.0, best), rms, highFreqRatio);
    }

    /**
     * Stateful strum gate. Feed every analysis window (4096 samples, 1024
     * hop in the app) with a millisecond timestamp; returns a confirmed
     * chord once per strum, or null. Pure Java, desktop-testable.
     */
    public static final class Gate {
        // Onset: fresh-hop level jumps from relative quiet.
        static final double ONSET_MIN_RMS = 0.032;
        static final double ONSET_JUMP = 2.3;      // vs quietest recent hop
        static final long ONSET_LOOKBACK_MS = 300;
        // Proof window after the onset.
        static final long SETTLE_MS = 70;          // strings still being struck
        static final long PROOF_MS = 680;
        static final int MIN_FRAMES = 16;
        static final double MIN_SAME_SHARE = 0.75; // frames naming the same chord
        static final double MIN_AVG_SCORE = 0.65;
        static final int MAX_NULL_STREAK = 2;
        // Envelope: fading like a strum, not level (voice/TV) or cut off.
        static final double MAX_LATE_EARLY_RATIO = 0.90;
        static final double MIN_LATE_EARLY_RATIO = 0.30;
        // A fresh jump this big during proof = next syllable / new sound.
        static final double REONSET_JUMP = 1.9;
        static final long REONSET_FROM_MS = 200;
        static final long REFRACTORY_MS = 400;     // after a confirmed chord
        static final long GAP_RESET_MS = 300;      // own voice/beep paused us
        // Nylon (v2.7): softer attack, faster fade, warmer spectrum.
        static final double NYLON_ONSET_MIN_RMS = 0.024;
        static final double NYLON_MIN_AVG_SCORE = 0.62;
        static final double NYLON_MIN_LATE_EARLY_RATIO = 0.20;
        static final double NYLON_MAX_AVG_HIGH_FREQ = 0.11;
        // Fundamental-dominant nylon strings beat against each other,
        // briefly hiding a chord tone: allow a longer null streak. The
        // 3/4-same-name share, score, envelope and onset bars still hold.
        static final int NYLON_MAX_NULL_STREAK = 4;
        // Same beating drops some frames entirely (a synthetic nylon G
        // names itself in ~70% of proof frames, nulls between): the
        // same-name share bar eases, every other proof bar stands.
        static final double NYLON_MIN_SAME_SHARE = 0.65;

        private final ArrayList<double[]> recentFresh = new ArrayList<>(); // {t, rms}
        private long lastFeedMs = -1;
        private long refractoryUntilMs = 0;
        private int capo = 0;   // fret the capo is on; 0 = Off (v2.3)
        private boolean standard = false;   // standard A440 vs Roger's lowered tuning (v2.6)
        private boolean nylon = false;      // nylon vs steel strings (v2.7, default steel)

        /** Set the capo fret (Off/1/2/3/4). Changing it drops any proof in progress. */
        public synchronized void setCapo(int capo) {
            capo = Tuning.clampCapo(capo);
            if (capo != this.capo) {
                this.capo = capo;
                candidate = false;
                votes.clear();
            }
        }

        public synchronized int capo() { return capo; }

        /** Set standard A440 (true) or Roger's lowered tuning (false). Changing it drops any proof. */
        public synchronized void setStandard(boolean standard) {
            if (standard != this.standard) {
                this.standard = standard;
                candidate = false;
                votes.clear();
            }
        }

        public synchronized boolean standard() { return standard; }

        /** Set nylon (true) or steel (false) strings. Changing it drops any proof. */
        public synchronized void setNylon(boolean nylon) {
            if (nylon != this.nylon) {
                this.nylon = nylon;
                candidate = false;
                votes.clear();
            }
        }

        public synchronized boolean nylon() { return nylon; }

        private double onsetMinRms() { return nylon ? NYLON_ONSET_MIN_RMS : ONSET_MIN_RMS; }

        private boolean candidate = false;
        private long onsetMs = 0;
        private double peakFresh = 0;
        private double minFreshSinceReonset = Double.MAX_VALUE;
        private int frames = 0, nullStreak = 0, maxNullStreak = 0;
        private final Map<String, double[]> votes = new HashMap<>(); // name -> {count, scoreSum}
        private double earlyRmsSum = 0, lateRmsSum = 0;
        private int earlyRmsCount = 0, lateRmsCount = 0;
        private double highFreqSum = 0;
        private int highFreqCount = 0;

        public synchronized void reset() {
            candidate = false;
            recentFresh.clear();
            lastFeedMs = -1;
            votes.clear();
        }

        public synchronized Result feed(float[] window, int sampleRate, long nowMs) {
            double fresh = freshRms(window);
            if (lastFeedMs >= 0 && nowMs - lastFeedMs > GAP_RESET_MS) {
                // Listening was paused (our own voice/beep/tone): whatever
                // was proving itself is gone; start from this sound level.
                candidate = false;
                recentFresh.clear();
            }
            lastFeedMs = nowMs;

            if (!candidate) {
                double quiet = Double.MAX_VALUE;
                for (double[] e : recentFresh)
                    if (nowMs - e[0] <= ONSET_LOOKBACK_MS) quiet = Math.min(quiet, e[1]);
                remember(nowMs, fresh);
                if (nowMs < refractoryUntilMs) return null;
                if (quiet == Double.MAX_VALUE) return null;   // no history yet
                if (fresh < onsetMinRms() || fresh < ONSET_JUMP * Math.max(quiet, 0.004))
                    return null;                              // no strum attack
                startCandidate(nowMs, fresh);
                return null;
            }

            // Candidate in progress.
            remember(nowMs, fresh);
            peakFresh = Math.max(peakFresh, fresh);
            long age = nowMs - onsetMs;

            if (age >= REONSET_FROM_MS) {
                // A new attack during proof (next syllable, or a fresh
                // strum) restarts the proof: speech never gets to finish
                // one, and a real second strum proves itself on its own.
                if (fresh >= onsetMinRms()
                        && fresh >= REONSET_JUMP * Math.max(minFreshSinceReonset, 0.004)
                        && age < PROOF_MS) {
                    startCandidate(nowMs, fresh);
                    return null;
                }
                minFreshSinceReonset = Math.min(minFreshSinceReonset, fresh);
            }

            if (age >= SETTLE_MS && age <= PROOF_MS) {
                frames++;
                Result r = detect(window, sampleRate, capo, standard, nylon);
                if (r == null) {
                    nullStreak++;
                    maxNullStreak = Math.max(maxNullStreak, nullStreak);
                } else {
                    nullStreak = 0;
                    double[] v = votes.get(r.name);
                    if (v == null) { v = new double[2]; votes.put(r.name, v); }
                    v[0]++; v[1] += r.score;
                    highFreqSum += r.highFreqRatio; highFreqCount++;
                }
                double wrms = windowRms(window);
                if (age >= 120 && age <= 320) { earlyRmsSum += wrms; earlyRmsCount++; }
                if (age >= PROOF_MS - 200) { lateRmsSum += wrms; lateRmsCount++; }
            }

            if (age < PROOF_MS) return null;
            candidate = false;
            Result confirmed = verdict();
            if (confirmed != null) refractoryUntilMs = nowMs + REFRACTORY_MS;
            return confirmed;
        }

        private Result verdict() {
            if (frames < MIN_FRAMES
                    || maxNullStreak > (nylon ? NYLON_MAX_NULL_STREAK : MAX_NULL_STREAK))
                return null;
            String bestName = null; double bestCount = 0, bestScoreSum = 0;
            for (Map.Entry<String, double[]> e : votes.entrySet()) {
                if (e.getValue()[0] > bestCount) {
                    bestCount = e.getValue()[0];
                    bestScoreSum = e.getValue()[1];
                    bestName = e.getKey();
                }
            }
            if (bestName == null
                    || bestCount < (nylon ? NYLON_MIN_SAME_SHARE : MIN_SAME_SHARE) * frames)
                return null;
            double avgScore = bestScoreSum / bestCount;
            if (avgScore < (nylon ? NYLON_MIN_AVG_SCORE : MIN_AVG_SCORE)) return null;
            if (highFreqCount == 0 || highFreqSum / highFreqCount > (nylon ? NYLON_MAX_AVG_HIGH_FREQ : 0.15)) return null;
            if (earlyRmsCount == 0 || lateRmsCount == 0) return null;
            double early = earlyRmsSum / earlyRmsCount;
            double late = lateRmsSum / lateRmsCount;
            if (early < (nylon ? NYLON_MIN_RMS : MIN_RMS)) return null;
            double ratio = late / early;
            if (ratio > MAX_LATE_EARLY_RATIO || ratio < (nylon ? NYLON_MIN_LATE_EARLY_RATIO : MIN_LATE_EARLY_RATIO)) return null;
            return new Result(bestName, avgScore, late, highFreqSum / highFreqCount);
        }

        private void startCandidate(long nowMs, double fresh) {
            candidate = true;
            onsetMs = nowMs;
            peakFresh = fresh;
            minFreshSinceReonset = Double.MAX_VALUE;
            frames = 0; nullStreak = 0; maxNullStreak = 0;
            votes.clear();
            earlyRmsSum = 0; lateRmsSum = 0; earlyRmsCount = 0; lateRmsCount = 0;
            highFreqSum = 0; highFreqCount = 0;
        }

        private void remember(long nowMs, double fresh) {
            recentFresh.add(new double[]{nowMs, fresh});
            while (!recentFresh.isEmpty() && nowMs - recentFresh.get(0)[0] > 1000)
                recentFresh.remove(0);
        }

        /** Level of the newest quarter of the window (the latest hop). */
        private static double freshRms(float[] w) {
            int from = w.length - w.length / 4;
            double s = 0;
            for (int i = from; i < w.length; i++) s += (double) w[i] * w[i];
            return Math.sqrt(s / (w.length - from));
        }

        private static double windowRms(float[] w) {
            double s = 0;
            for (float v : w) s += (double) v * v;
            return Math.sqrt(s / w.length);
        }
    }

    private static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            double wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double cwr = 1, cwi = 0;
                for (int j = 0; j < len / 2; j++) {
                    int u = i + j, v = u + len / 2;
                    double vr = re[v] * cwr - im[v] * cwi;
                    double vi = re[v] * cwi + im[v] * cwr;
                    re[v] = re[u] - vr; im[v] = im[u] - vi;
                    re[u] += vr;        im[u] += vi;
                    double nwr = cwr * wr - cwi * wi;
                    cwi = cwr * wi + cwi * wr; cwr = nwr;
                }
            }
        }
    }
}
