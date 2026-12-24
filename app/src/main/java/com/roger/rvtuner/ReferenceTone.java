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
 * The "Play the correct tone" sound: a rich, guitar-like note in true
 * stereo. Pure Java so both channels can be tested on a desktop JVM.
 *
 * Really stereo, but never at the expense of the pitch. Every partial in
 * both ears is an exact harmonic of the string's target frequency — there
 * is no detuned chorus voice, no vibrato and no moving delay, so nothing
 * can pull the heard pitch off the target. The stereo width comes only
 * from things that cannot change pitch:
 *  - the fundamental sits strong and equal in the middle (that is the
 *    pitch Roger tunes to, and it survives a phone's mono-ish speakers);
 *  - the harmonics above it are panned differently left and right, with
 *    fixed phase offsets, like a real string heard from two ears;
 *  - quiet early room reflections arrive at different fixed delays in
 *    each ear, giving the note a room around it.
 */
public final class ReferenceTone {

    public static final double SECONDS = 2.5;

    // Harmonic levels left / right. Harmonic 1 is identical in both ears;
    // the rest lean alternate ways so the tone is wide, not lopsided.
    private static final double[] LEFT  = {1.00, 0.62, 0.20, 0.30, 0.09, 0.15, 0.05, 0.08};
    private static final double[] RIGHT = {1.00, 0.38, 0.40, 0.14, 0.20, 0.07, 0.11, 0.04};
    // Fixed phase offsets (radians) for the harmonics; fundamental in phase.
    private static final double[] PHASE_L = {0, 0.4, 1.1, 0.2, 1.7, 0.9, 2.3, 0.5};
    private static final double[] PHASE_R = {0, 2.2, 0.3, 1.9, 0.6, 2.6, 1.2, 2.9};
    // Early reflections: {delay ms, gain} — different walls for each ear.
    private static final double[][] ROOM_L = {{9, 0.20}, {19, 0.12}, {31, 0.08}, {47, 0.05}};
    private static final double[][] ROOM_R = {{13, 0.20}, {23, 0.12}, {37, 0.08}, {53, 0.05}};

    private ReferenceTone() {}

    /**
     * @return interleaved stereo 16-bit PCM (left, right, left, right, ...)
     *         for AudioFormat.CHANNEL_OUT_STEREO
     */
    public static short[] renderStereo(double hz, int sampleRate) {
        int frames = (int) Math.round(SECONDS * sampleRate);
        double[] left = voice(hz, sampleRate, frames, LEFT, PHASE_L);
        double[] right = voice(hz, sampleRate, frames, RIGHT, PHASE_R);
        addRoom(left, sampleRate, ROOM_L);
        addRoom(right, sampleRate, ROOM_R);
        // The fundamental goes on last, identical and dry in both ears, so
        // the room reflections can never comb-filter it louder in one ear
        // than the other: the pitch Roger tunes to is dead centre.
        for (int i = 0; i < frames; i++) {
            double t = (double) i / sampleRate;
            double fund = Math.sin(2 * Math.PI * hz * t) * Math.exp(-t * 1.30) * envelope(t);
            left[i] += fund;
            right[i] += fund;
        }

        // One gain for both ears (keeps the stereo balance), no clipping.
        double peak = 0;
        for (int i = 0; i < frames; i++)
            peak = Math.max(peak, Math.max(Math.abs(left[i]), Math.abs(right[i])));
        double gain = peak > 0 ? 27000.0 / peak : 0;
        short[] pcm = new short[frames * 2];
        for (int i = 0; i < frames; i++) {
            pcm[2 * i] = (short) Math.round(left[i] * gain);
            pcm[2 * i + 1] = (short) Math.round(right[i] * gain);
        }
        return pcm;
    }

    /** One ear: plucked-string harmonics, higher ones fading faster. */
    private static double[] voice(double hz, int sampleRate, int frames,
                                  double[] levels, double[] phases) {
        double[] x = new double[frames];
        for (int i = 0; i < frames; i++) {
            double t = (double) i / sampleRate;
            double v = 0;
            for (int k = 2; k <= levels.length; k++)   // fundamental added separately
                v += levels[k - 1] * Math.sin(2 * Math.PI * hz * k * t + phases[k - 1])
                        * Math.exp(-t * (0.85 + 0.45 * k));
            x[i] = v * envelope(t);
        }
        return x;
    }

    /** Soft pick attack, and a clean fade at the very end (no click). */
    private static double envelope(double t) {
        return Math.min(1, t / 0.006) * Math.min(1, Math.max(0, (SECONDS - t) / 0.15));
    }

    /** Fixed-delay early reflections, from a copy so taps never feed taps. */
    private static void addRoom(double[] x, int sampleRate, double[][] taps) {
        double[] dry = x.clone();
        for (double[] tap : taps) {
            int delay = (int) Math.round(tap[0] * sampleRate / 1000.0);
            for (int i = delay; i < x.length; i++) x[i] += tap[1] * dry[i - delay];
        }
    }
}
