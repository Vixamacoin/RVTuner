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
 * Pure-Java logic behind the v2.0 screen: note names, the chromatic
 * (standard A440) reading, the meter scale and where the six string
 * buttons sit around the headstock. Kept free of Android classes so it
 * can be tested on a desktop JVM, and so the drawing code and the tests
 * agree about the layout.
 *
 * All of this is original work for RVTuner. Roger's own requirements win
 * over any other tuner: his easier-tuning targets (see Tuning), the
 * string-only filter, the in-tune beep and green light, and the stereo
 * reference tone are unchanged by the redesign.
 */
public final class TunerUi {

    private TunerUi() {}

    // ----- Guitar strings -----
    /** Note + octave for each string, low to high (Tuning.FREQS order). */
    public static final String[] STRING_NOTES = {"E2", "A2", "D3", "G3", "B3", "E4"};
    /** MIDI numbers of those notes, for the semitone labels at the meter ends. */
    public static final int[] STRING_MIDI = {40, 45, 50, 55, 59, 64};
    /** String numbers as guitarists count them, low to high. */
    public static final int[] STRING_NUMBERS = {6, 5, 4, 3, 2, 1};

    /**
     * Buttons flanking the headstock, the way the tuners really sit:
     * left side top to bottom D3 A2 E2, right side G3 B3 E4 (the string
     * nearest the nut is at the bottom of each side). Values are indexes
     * into Tuning.FREQS.
     */
    public static final int[] LEFT_BUTTONS  = {2, 1, 0};
    public static final int[] RIGHT_BUTTONS = {3, 4, 5};

    // ----- Meter scale -----
    /** The arc shows +/-50 cents across (almost) a semicircle. */
    public static final double SCALE_CENTS = 50.0;
    public static final double SCALE_DEGREES = 88.0;   // each way from vertical

    /** Needle angle in degrees from vertical, clamped to the arc. */
    public static double angleForCents(double cents) {
        double c = Math.max(-SCALE_CENTS, Math.min(SCALE_CENTS, cents));
        return c / SCALE_CENTS * SCALE_DEGREES;
    }

    /**
     * Where each of the eleven MeterLights sits on the arc, in cents.
     * The outer lights sit a little inside the ends so the far-flat and
     * far-sharp reds are not clipped by the screen edge.
     */
    public static final double[] LIGHT_CENTS =
            {-46, -35, -25, -16, -8.5, 0, 8.5, 16, 25, 35, 46};

    // ----- Chromatic mode (standard A440) -----
    private static final String[] NOTE_NAMES =
            {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};

    public static String noteName(int midi) {
        return NOTE_NAMES[((midi % 12) + 12) % 12] + (midi / 12 - 1);
    }

    public static double midiHz(int midi) {
        return 440.0 * Math.pow(2.0, (midi - 69) / 12.0);
    }

    /** Nearest equal-tempered (A440) note to a frequency. */
    public static int nearestMidi(double hz) {
        return (int) Math.round(69 + 12 * Math.log(hz / 440.0) / Math.log(2.0));
    }

    // ----- Screen layout, in design units (400 wide) -----
    // The view scales these by width/400. Heights that depend on the phone
    // (headstock bottom, tone button) are taken from the real height, so a
    // taller or shorter screen stretches the headstock, never the meter.
    public static final float DESIGN_W = 400f;
    public static final float METER_CY = 362f;      // needle pivot
    public static final float METER_R = 178f;       // outer tick radius
    public static final float HEAD_TOP = 452f;
    public static final float BUTTON_X = 60f;       // from each edge
    public static final float BUTTON_R = 30f;
    public static final float BUTTON_R_ACTIVE = 34f;
    public static final float TONE_H = 54f;

    /** Y of the three button/peg rows for a headstock from top to bottom. */
    public static float rowY(float top, float bottom, int row) {
        float[] f = {0.17f, 0.50f, 0.83f};
        return top + (bottom - top) * f[row];
    }
}
