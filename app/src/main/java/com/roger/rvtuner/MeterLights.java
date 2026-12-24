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
 * The LED lights across the meter. Pure Java so the light logic can be
 * tested on a desktop JVM.
 *
 * Eleven lights: five red on the flat side, one green in the middle, five
 * red on the sharp side. The green middle light is on only when the string
 * is in tune (within +/-5 cents, the same green zone as the beep). Out of
 * tune, red lights fill in from the flat (or sharp) edge toward the middle
 * as the pitch gets closer, so Roger can watch the lights walk from flat
 * to the middle while he turns the peg — then the reds go out and the
 * green middle light comes on.
 */
public final class MeterLights {

    public static final int COUNT = 11;
    public static final int CENTER = 5;

    // Side lights, from the middle out: 5-12, 12-20, 20-30, 30-40, over 40 cents.
    private static final double[] EDGES = {5.0, 12.0, 20.0, 30.0, 40.0};

    private MeterLights() {}

    public static boolean inTune(double cents) {
        return Math.abs(cents) <= InTuneBeepGate.IN_TUNE_CENTS;
    }

    /**
     * The light the pitch has reached: CENTER when in tune, otherwise the
     * red light nearest the middle that is on (0..4 flat, 6..10 sharp).
     * Symmetric: activeIndex(-c) is the mirror of activeIndex(c).
     */
    public static int activeIndex(double cents) {
        double a = Math.abs(cents);
        if (a <= EDGES[0]) return CENTER;
        int step = 1;                       // lights away from the middle
        while (step < CENTER && a > EDGES[step]) step++;
        return cents < 0 ? CENTER - step : CENTER + step;
    }

    /**
     * In tune: only the green middle. Flat: the red lights from the flat
     * edge up to the one the pitch has reached. Sharp: the mirror image.
     */
    public static boolean isLit(int index, double cents) {
        int active = activeIndex(cents);
        if (active == CENTER) return index == CENTER;
        return active < CENTER ? index <= active : index >= active;
    }
}
