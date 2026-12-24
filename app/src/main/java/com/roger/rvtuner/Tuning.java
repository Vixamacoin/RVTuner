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
 * Tuning targets. Pure Java so auto-detection can be tested on a desktop JVM.
 *
 * Two tunings (v2.6, for F-Droid / other players):
 *
 *  - Roger's easier tuning (the original; still Roger's own choice):
 *    E A D G B e = 78.91 / 105.33 / 140.59 / 187.68 / 236.45 / 315.63 Hz.
 *    Steel strings felt too tight at normal standard tuning, so in v1.5
 *    Roger chose a 315.63 Hz thin high e and every other string is aligned
 *    to it by the same ratio (standard x 315.63/329.63, about 75 cents
 *    below standard — less than a half step), so all strings match each
 *    other. (v1.2/v1.3 were aligned down to a 300 Hz high e; v1.4 was
 *    standard.)
 *  - Standard A440: 82.41 / 110.00 / 146.83 / 196.00 / 246.94 / 329.63 Hz
 *    (exact equal-temperament values below), for everyone else.
 *
 * Default (v2.7, Roger's decision Dec 23, 2026): a NEW user starts in
 * standard A440; Roger's easier tuning is a settings choice. An existing
 * install upgrading keeps whatever it had — a saved choice wins, and an
 * upgrade with no saved choice keeps the easier tuning it always had, so
 * Roger's own guitar is never silently retargeted. See
 * resolveStandardTuning().
 *
 * Capo mode (v2.3, Roger's ask Dec 22, 2026): with a capo on fret N
 * every string sounds N semitones higher, so the tuning target for a
 * string is its open target shifted up N semitones — the tuner then
 * reads in tune instead of saying "tune down" just because the capo is
 * on. Capo 0 (Off) is exactly the original behaviour. The chord
 * detector uses the same N the other way: it subtracts N semitones so
 * it names the shape held, not the sounding pitch.
 */
public final class Tuning {

    /** Roger's easier tuning, high e 315.63 Hz. Roger's own choice. */
    public static final double[] FREQS = {78.91, 105.33, 140.59, 187.68, 236.45, 315.63};

    /** Standard A440 tuning, high e 329.63 Hz (exact MIDI 40/45/50/55/59/64). */
    public static final double[] STANDARD_FREQS = {
            82.4068892282175, 110.0, 146.8323839587038,
            195.99771799087463, 246.94165062806206, 329.6275569128699};

    /** How far Roger's tuning sits under standard, in semitones (~75 cents). */
    public static final double LOWERED_SHIFT_SEMITONES = 0.75;

    /** Capo frets Roger asked for: Off (0), 1, 2, 3, 4. */
    public static final int MAX_CAPO = 4;

    private Tuning() {}

    /**
     * Which tuning to start in (v2.7). A saved choice always wins. With
     * no saved choice, a fresh install starts in standard A440 (new
     * F-Droid users), while an upgrade of an existing install keeps
     * Roger's easier tuning — the behaviour every version before v2.7
     * had — so nobody's guitar is silently retargeted by updating.
     *
     * @param savedChoicePresent whether the standard_tuning setting exists
     * @param savedStandard      its value when present
     * @param upgradeInstall     true when this install existed before
     *                           (app updated, or settings already present)
     */
    public static boolean resolveStandardTuning(boolean savedChoicePresent,
                                                boolean savedStandard,
                                                boolean upgradeInstall) {
        if (savedChoicePresent) return savedStandard;
        return !upgradeInstall;
    }

    /** Keep any stored/typed capo value inside Off..4. */
    public static int clampCapo(int capo) {
        return Math.max(0, Math.min(MAX_CAPO, capo));
    }

    /** Open-string targets for the chosen tuning. */
    public static double[] freqs(boolean standard) {
        return standard ? STANDARD_FREQS : FREQS;
    }

    /**
     * Tuning target for a string with a capo on fret {@code capo}:
     * the open target shifted up that many semitones. Capo 0 in Roger's
     * tuning returns the original target exactly.
     */
    public static double freq(int string, int capo) {
        return freq(string, capo, false);
    }

    /** As freq(), in standard A440 when {@code standard} is true. */
    public static double freq(int string, int capo, boolean standard) {
        return freqs(standard)[string] * Math.pow(2.0, clampCapo(capo) / 12.0);
    }

    /** "Off", "1", "2", "3" or "4" — how the capo setting is shown. */
    public static String capoLabel(int capo) {
        return clampCapo(capo) == 0 ? "Off" : String.valueOf(clampCapo(capo));
    }

    /**
     * Nearest string by musical distance (cents), not raw Hz, so a string
     * at its target is unambiguously its own string (the B/high-E boundary,
     * for example, is about 273 Hz in Roger's tuning).
     */
    public static int nearestString(double hz) {
        return nearestString(hz, 0, false);
    }

    /** Nearest string with a capo on: targets shift up with the capo. */
    public static int nearestString(double hz, int capo) {
        return nearestString(hz, capo, false);
    }

    /** Nearest string in the chosen tuning, capo targets included. */
    public static int nearestString(double hz, int capo, boolean standard) {
        int idx = 0;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < FREQS.length; i++) {
            double c = Math.abs(PitchDetector.centsBetween(hz, freq(i, capo, standard)));
            if (c < best) { best = c; idx = i; }
        }
        return idx;
    }
}
