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

/**
 * YIN-style monophonic pitch detector, tuned for a guitar.
 * Pure Java (no Android imports) so it can be unit tested on a desktop JVM.
 *
 * Reference: de Cheveigne & Kawahara, "YIN, a fundamental frequency
 * estimator for speech and music" (2002) - difference function,
 * cumulative mean normalized difference, absolute threshold, and
 * parabolic interpolation.
 */
public final class PitchDetector {

    public static final double MIN_HZ = 60.0;    // below the low E (78.91), with slack
    public static final double MAX_HZ = 500.0;   // above the high E (315.63 Hz), with slack
    private static final double THRESHOLD = 0.12;
    private static final double RMS_GATE = 0.008; // normalized samples, -42 dBFS

    public static final class Result {
        public final double hz;
        public final double confidence; // 0..1
        public final double rms;
        // Spectral shape at the detected pitch, used by StringSoundFilter to
        // tell a plucked string from voices and room noise (see that class).
        public final double harmonicRatio;    // share of 50-5000 Hz energy sitting on harmonics of hz
        public final double highFreqRatio;    // share of 50-12000 Hz energy above 4000 Hz (hiss, consonants)
        public final double lowHarmonicShare; // share of harmonic energy in harmonics 1-3
        Result(double hz, double confidence, double rms,
               double harmonicRatio, double highFreqRatio, double lowHarmonicShare) {
            this.hz = hz; this.confidence = confidence; this.rms = rms;
            this.harmonicRatio = harmonicRatio;
            this.highFreqRatio = highFreqRatio;
            this.lowHarmonicShare = lowHarmonicShare;
        }
    }

    private PitchDetector() {}

    /** @param x normalized samples in [-1,1]; @return result, or null if too quiet / no clear pitch */
    public static Result detect(float[] x, int sampleRate) {
        int n = x.length;
        if (n < 1024) return null;

        // Remove DC offset and measure level.
        double mean = 0;
        for (float v : x) mean += v;
        mean /= n;
        double[] s = new double[n];
        double sumSq = 0;
        for (int i = 0; i < n; i++) { s[i] = x[i] - mean; sumSq += s[i] * s[i]; }
        double rms = Math.sqrt(sumSq / n);
        if (rms < RMS_GATE) return null;

        int tauMin = Math.max(2, (int) Math.floor(sampleRate / MAX_HZ));
        int tauMax = Math.min(n / 2 - 1, (int) Math.ceil(sampleRate / MIN_HZ));
        if (tauMax <= tauMin) return null;

        // Difference function over a fixed integration window.
        int w = n - tauMax;
        double[] d = new double[tauMax + 1];
        for (int tau = 1; tau <= tauMax; tau++) {
            double acc = 0;
            for (int i = 0; i < w; i++) {
                double diff = s[i] - s[i + tau];
                acc += diff * diff;
            }
            d[tau] = acc;
        }

        // Cumulative mean normalized difference function.
        double[] cmnd = new double[tauMax + 1];
        cmnd[0] = 1.0;
        double running = 0;
        for (int tau = 1; tau <= tauMax; tau++) {
            running += d[tau];
            cmnd[tau] = (running == 0) ? 1.0 : d[tau] * tau / running;
        }

        // Absolute threshold: first dip below threshold, then walk to its minimum.
        int tauEst = -1;
        for (int tau = tauMin; tau <= tauMax; tau++) {
            if (cmnd[tau] < THRESHOLD) {
                while (tau + 1 <= tauMax && cmnd[tau + 1] < cmnd[tau]) tau++;
                tauEst = tau;
                break;
            }
        }
        if (tauEst < 0) {
            // No dip under threshold: accept the global minimum only if it is still convincing.
            int best = tauMin;
            for (int tau = tauMin; tau <= tauMax; tau++) if (cmnd[tau] < cmnd[best]) best = tau;
            if (cmnd[best] > 0.25) return null;
            tauEst = best;
        }

        // Parabolic interpolation around the minimum for sub-sample accuracy.
        double shift = 0;
        if (tauEst > 1 && tauEst < tauMax) {
            double a = cmnd[tauEst - 1], b = cmnd[tauEst], c = cmnd[tauEst + 1];
            double denom = a + c - 2 * b;
            if (denom != 0) shift = 0.5 * (a - c) / denom;
            if (shift > 1) shift = 1; else if (shift < -1) shift = -1;
        }
        double hz = sampleRate / (tauEst + shift);
        if (hz < MIN_HZ || hz > MAX_HZ) return null;
        double confidence = Math.max(0, Math.min(1, 1.0 - cmnd[tauEst]));
        if (confidence < 0.70) return null;
        double[] shape = spectralShape(s, sampleRate, hz);
        return new Result(hz, confidence, rms, shape[0], shape[1], shape[2]);
    }

    /**
     * Spectral shape around a candidate pitch, from one Hann-windowed FFT.
     *
     * A plucked string puts nearly all of its energy exactly on the harmonic
     * series of its fundamental, most of it in the first few harmonics, and
     * very little above a few kHz. Speech and room noise do not: consonants
     * and breath are broadband and bright, vowel formants push energy up into
     * higher harmonics, and fans/TV/traffic smear energy everywhere. These
     * three numbers let StringSoundFilter reject most of that without ever
     * needing to know what a voice "is".
     *
     * @return {harmonicRatio, highFreqRatio, lowHarmonicShare}, each 0..1
     */
    private static double[] spectralShape(double[] s, int sampleRate, double hz) {
        int n = 1;
        while (n * 2 <= s.length) n *= 2;          // largest power of two that fits
        double[] re = new double[n], im = new double[n];
        for (int i = 0; i < n; i++)
            re[i] = s[i] * (0.5 - 0.5 * Math.cos(2 * Math.PI * i / (n - 1)));   // Hann
        fft(re, im);
        double binHz = (double) sampleRate / n;
        double[] power = new double[n / 2];
        for (int i = 0; i < power.length; i++) power[i] = re[i] * re[i] + im[i] * im[i];

        double band = 0, wide = 0, high = 0;
        for (int i = 1; i < power.length; i++) {
            double f = i * binHz;
            if (f >= 50 && f <= 5000) band += power[i];
            if (f >= 50 && f <= 12000) wide += power[i];
            if (f > 4000 && f <= 12000) high += power[i];
        }
        // Energy on the harmonic series: +-2 bins around each harmonic (the
        // Hann main lobe), harmonics up to 3.5 kHz, each bin counted once.
        boolean[] counted = new boolean[power.length];
        double harmonic = 0, lowHarmonic = 0;
        for (int k = 1; k <= 24 && k * hz <= 3500; k++) {
            int centre = (int) Math.round(k * hz / binHz);
            for (int i = centre - 2; i <= centre + 2; i++) {
                if (i < 1 || i >= power.length || counted[i]) continue;
                counted[i] = true;
                harmonic += power[i];
                if (k <= 3) lowHarmonic += power[i];
            }
        }
        return new double[] {
            band > 0 ? Math.min(1, harmonic / band) : 0,
            wide > 0 ? high / wide : 1,
            harmonic > 0 ? lowHarmonic / harmonic : 0
        };
    }

    /** In-place iterative radix-2 FFT; length must be a power of two. */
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
        for (int len = 2; len <= n; len *= 2) {
            double ang = -2 * Math.PI / len;
            double wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double cwr = 1, cwi = 0;
                for (int j = 0; j < len / 2; j++) {
                    int a = i + j, b = a + len / 2;
                    double vr = re[b] * cwr - im[b] * cwi;
                    double vi = re[b] * cwi + im[b] * cwr;
                    re[b] = re[a] - vr; im[b] = im[a] - vi;
                    re[a] += vr;        im[a] += vi;
                    double t = cwr * wr - cwi * wi;
                    cwi = cwr * wi + cwi * wr; cwr = t;
                }
            }
        }
    }

    public static double centsBetween(double hz, double targetHz) {
        return 1200.0 * (Math.log(hz / targetHz) / Math.log(2.0));
    }
}
