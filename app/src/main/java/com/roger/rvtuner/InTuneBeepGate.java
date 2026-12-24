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
 * Decides when the "in tune" beep may sound. Pure Java so it can be tested
 * on a desktop JVM.
 *
 * Rules:
 *  - The reading must stay within +/-5 cents (the app's green zone) for a
 *    short stable period, so a needle merely passing through center, or a
 *    single noisy reading, never beeps.
 *  - It beeps once, then disarms. It re-arms only after the string clearly
 *    leaves the green zone (past +/-10 cents, a little hysteresis so wobble
 *    right at the 5-cent edge cannot beep over and over), after a gap in
 *    readings (a new pluck), on a string change, or on an explicit reset.
 */
public final class InTuneBeepGate {

    public static final double IN_TUNE_CENTS = 5.0;
    public static final double REARM_CENTS = 10.0;
    public static final long STABLE_MS = 350;
    public static final long GAP_MS = 1000;   // longer than the beep pause, so a beep never re-arms itself

    private boolean armed = true;
    private int string = -1;
    private long inTuneSinceMs = 0;
    private long lastUpdateMs = 0;

    public void reset() {
        armed = true;
        string = -1;
        inTuneSinceMs = 0;
        lastUpdateMs = 0;
    }

    /** @return true exactly once, at the moment the beep should sound */
    public boolean update(int stringIndex, double cents, long nowMs) {
        if (stringIndex != string || (lastUpdateMs != 0 && nowMs - lastUpdateMs > GAP_MS)) {
            // String change, or readings stopped for a while (new pluck).
            armed = true;
            inTuneSinceMs = 0;
            string = stringIndex;
        }
        lastUpdateMs = nowMs;

        if (Math.abs(cents) > REARM_CENTS) {
            armed = true;
            inTuneSinceMs = 0;
            return false;
        }
        if (Math.abs(cents) > IN_TUNE_CENTS) {
            // Just outside the green: not stable in tune, but not a clear
            // departure either, so keep the armed/disarmed state as it is.
            inTuneSinceMs = 0;
            return false;
        }
        if (!armed) return false;
        if (inTuneSinceMs == 0) {
            inTuneSinceMs = nowMs;
            return false;
        }
        if (nowMs - inTuneSinceMs >= STABLE_MS) {
            armed = false;
            inTuneSinceMs = 0;
            return true;
        }
        return false;
    }
}
