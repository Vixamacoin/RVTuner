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

import java.util.ArrayDeque;

/**
 * Decides whether a detected pitch is a guitar string, or something else in
 * the room — talking, singing, TV, a fan. Pure Java so it can be tested on
 * a desktop JVM.
 *
 * No single measurement separates a string from a voice (a held sung vowel
 * is harmonic too), so a sound must pass three independent checks before
 * the needle is allowed to move at all:
 *
 *  1. String-shaped spectrum, every frame. A plucked string puts nearly
 *     all its energy exactly on the harmonic series of its fundamental,
 *     much of it in the first three harmonics, and little above 4 kHz.
 *     That rejects consonants, breath, hiss, fans, traffic and most room
 *     noise, whose energy is broadband and bright. The pitch must also be
 *     in this guitar's range (and, when Roger has tapped a string, within
 *     350 cents of that string), which alone rejects mains hum at 60 Hz
 *     and most higher voices and TV sounds.
 *  2. A pitch that holds still. A string stays where it was plucked;
 *     speech pitch slides hundreds of cents per syllable and stops between
 *     syllables, and singing vibrato swings roughly +/-50-100 cents
 *     several times a second. So a new sound is only believed after its
 *     pitch has stayed within a 30-cent window, with no gaps, for at
 *     least 320 ms. Speech and vibrato never manage that.
 *  3. A pluck's envelope: gradual decay. A string is loudest at the pluck
 *     and then steadily fades; a held voice, hum or fan stays level (or
 *     swells), and a voice that does stop drops away suddenly at the end
 *     of the note. So the level must already be fading 150 ms ago and be
 *     at least 9% below its peak now. A long-sustaining string simply
 *     takes a little longer to be believed, because the candidate is kept
 *     while it keeps fading.
 *
 * Once a string is believed ("locked"), following frames only need the
 * spectral check and to be near the last reading, so the needle follows
 * normally while Roger turns a tuning peg. A sound at a different pitch
 * does not steal the needle either: it must prove itself as a new string
 * first, so a word spoken over a ringing string is simply ignored.
 *
 * Honest limits: this is strong filtering, not voice recognition. A
 * straight (no-vibrato) sung note that fades out slowly and steadily, a
 * piano or another guitar on TV at a similar pitch, or a whistle that
 * decays like a pluck can still get through, because acoustically they
 * really do resemble a string. Talking, ordinary singing with vibrato,
 * and room noise should not.
 */
public final class StringSoundFilter {

    // This guitar's plausible range in Roger's easier tuning: low E is
    // 78.91 Hz, high e 315.63 Hz, with roughly 300 cents of slack each
    // way for a badly detuned string (66.4 / 375.3 Hz). Standard A440
    // mode (v2.6) scales the whole range up by 329.63/315.63.
    static final double MIN_HZ = 66.0;
    static final double MAX_HZ = 376.0;
    static final double SELECTED_CENTS = 350.0;

    // Frame spectrum (see PitchDetector.spectralShape). Deliberately
    // permissive: a bright acoustic string, a weak phone-microphone
    // fundamental, or a string over some room noise must still pass.
    static final double MIN_CONFIDENCE = 0.80;
    static final double MIN_HARMONIC_RATIO = 0.60;
    static final double MAX_HIGH_FREQ_RATIO = 0.25;
    static final double MIN_LOW_HARMONIC_SHARE = 0.45;

    // Nylon strings (v2.7, classical guitar; steel is the default):
    // warmer and softer — energy sits in the first harmonics, almost
    // nothing bright above 4 kHz, and the note fades faster. So the
    // brightness bar is stricter (which also keeps consonants/hiss out),
    // the low-harmonic share bar is higher, and confidence/harmonic bars
    // ease a little for a soft fingertip pluck. The pitch-stability and
    // fading-envelope proof below is unchanged, so talking and singing
    // are still rejected.
    static final double NYLON_MIN_CONFIDENCE = 0.78;
    static final double NYLON_MIN_HARMONIC_RATIO = 0.55;
    static final double NYLON_MAX_HIGH_FREQ_RATIO = 0.18;
    static final double NYLON_MIN_LOW_HARMONIC_SHARE = 0.55;

    // Proving a new sound is a string.
    static final long STABLE_MS = 320;        // pitch must hold still this long
    static final double STABLE_CENTS = 30.0;  // ...within this total window
    static final int MIN_FRAMES = 6;
    static final long MAX_GAP_MS = 120;       // syllable gaps break a candidate
    static final double DECAY_RATIO = 0.91;   // level now vs the candidate's peak
    static final double EARLY_DECAY_RATIO = 0.97; // level 150 ms ago: fading, not cut off
    static final long DECAY_LOOKBACK_MS = 150;
    static final long CANDIDATE_KEEP_MS = 1600;

    // Following a believed string.
    static final double TRACK_CENTS = 80.0;   // per frame; a tuning peg moves far slower
    static final long LOCK_GAP_MS = 700;      // longer than the in-tune beep pause

    private static final class Frame {
        final long t; final double hz; final double rms;
        Frame(long t, double hz, double rms) { this.t = t; this.hz = hz; this.rms = rms; }
    }

    private final ArrayDeque<Frame> candidate = new ArrayDeque<>();
    private boolean locked = false;
    private boolean justLocked = false;
    private double lastHz = 0;
    private long lastAcceptedMs = 0;

    public synchronized void reset() {
        candidate.clear();
        locked = false;
        justLocked = false;
        lastHz = 0;
        lastAcceptedMs = 0;
    }

    /** True on the frame a new string was first believed (caller clears its smoothing). */
    public synchronized boolean justLocked() { return justLocked; }

    public synchronized boolean isLocked() { return locked; }

    /** Spectral/range check for one frame; no memory of earlier frames. */
    static boolean stringShaped(PitchDetector.Result r, int selectedString) {
        return stringShaped(r, selectedString, 0, false);
    }

    /**
     * As above, with a capo on fret {@code capo}: the plausible range and
     * the tapped string's target shift up with the capo, so a capoed
     * string is still believed (capo 4 high e is ~398 Hz, past the old
     * 376 Hz ceiling). Capo 0 is exactly the original check.
     */
    static boolean stringShaped(PitchDetector.Result r, int selectedString, int capo) {
        return stringShaped(r, selectedString, capo, false);
    }

    /**
     * As above, in standard A440 when {@code standard} is true: the
     * plausible range and the tapped target follow standard tuning.
     */
    static boolean stringShaped(PitchDetector.Result r, int selectedString, int capo,
                                boolean standard) {
        return stringShaped(r, selectedString, capo, standard, false);
    }

    /** As above, with nylon-string spectral bars when {@code nylon} is true. */
    static boolean stringShaped(PitchDetector.Result r, int selectedString, int capo,
                                boolean standard, boolean nylon) {
        double shift = Math.pow(2.0, Tuning.clampCapo(capo) / 12.0)
                * (standard ? Tuning.STANDARD_FREQS[5] / Tuning.FREQS[5] : 1.0);
        if (r.hz < MIN_HZ * shift || r.hz > MAX_HZ * shift) return false;
        if (selectedString >= 0
                && Math.abs(PitchDetector.centsBetween(
                        r.hz, Tuning.freq(selectedString, capo, standard))) > SELECTED_CENTS)
            return false;
        return r.confidence >= (nylon ? NYLON_MIN_CONFIDENCE : MIN_CONFIDENCE)
                && r.harmonicRatio >= (nylon ? NYLON_MIN_HARMONIC_RATIO : MIN_HARMONIC_RATIO)
                && r.highFreqRatio <= (nylon ? NYLON_MAX_HIGH_FREQ_RATIO : MAX_HIGH_FREQ_RATIO)
                && r.lowHarmonicShare >= (nylon ? NYLON_MIN_LOW_HARMONIC_SHARE
                                                : MIN_LOW_HARMONIC_SHARE);
    }

    /**
     * Feed one detected pitch (never null; gaps are seen from timestamps).
     * @param selectedString tapped string, or -1 for auto-detect
     * @return true if this reading may be shown on the needle
     */
    public boolean accept(PitchDetector.Result r, long nowMs, int selectedString) {
        return accept(r, nowMs, selectedString, 0, false);
    }

    /** As accept(), with the capo fret the targets are shifted by. */
    public boolean accept(PitchDetector.Result r, long nowMs, int selectedString, int capo) {
        return accept(r, nowMs, selectedString, capo, false);
    }

    /** As accept(), in standard A440 when {@code standard} is true. */
    public boolean accept(PitchDetector.Result r, long nowMs, int selectedString,
                          int capo, boolean standard) {
        return accept(r, nowMs, selectedString, capo, standard, false);
    }

    /** As accept(), with nylon-string bars when {@code nylon} is true. */
    public synchronized boolean accept(PitchDetector.Result r, long nowMs, int selectedString,
                                       int capo, boolean standard, boolean nylon) {
        justLocked = false;
        if (locked && nowMs - lastAcceptedMs > LOCK_GAP_MS) {
            locked = false;               // the string stopped; next sound proves itself
            candidate.clear();
        }
        if (!stringShaped(r, selectedString, capo, standard, nylon)) return false;

        if (locked && Math.abs(PitchDetector.centsBetween(r.hz, lastHz)) <= TRACK_CENTS) {
            lastHz = r.hz;
            lastAcceptedMs = nowMs;
            candidate.clear();            // the ringing string is still the sound
            return true;
        }
        // Not locked, or a jump to a different pitch while a string rings:
        // either way the new sound must prove itself below before it may
        // move the needle. A word over a ringing string never does.

        if (!candidate.isEmpty() && nowMs - candidate.peekLast().t > MAX_GAP_MS)
            candidate.clear();            // broken up, like syllables
        candidate.addLast(new Frame(nowMs, r.hz, r.rms));
        // Keep the newest contiguous stretch whose pitch holds still. Speech
        // sliding and vibrato swinging keep throwing their own history away,
        // so their stretch never gets long enough.
        while (candidate.size() > 1 && pitchRangeCents() > STABLE_CENTS) candidate.removeFirst();
        while (candidate.size() > 1 && nowMs - candidate.peekFirst().t > CANDIDATE_KEEP_MS)
            candidate.removeFirst();

        if (!proven(nowMs)) return false;
        locked = true;
        justLocked = true;
        lastHz = r.hz;
        lastAcceptedMs = nowMs;
        candidate.clear();
        return true;
    }

    private double pitchRangeCents() {
        double lo = Double.MAX_VALUE, hi = 0;
        for (Frame f : candidate) { lo = Math.min(lo, f.hz); hi = Math.max(hi, f.hz); }
        return candidate.isEmpty() ? 0 : PitchDetector.centsBetween(hi, lo);
    }

    /** Stable long enough, and fading gradually like a pluck. */
    private boolean proven(long nowMs) {
        if (candidate.size() < MIN_FRAMES) return false;
        if (nowMs - candidate.peekFirst().t < STABLE_MS) return false;
        double peak = 0;
        for (Frame f : candidate) peak = Math.max(peak, f.rms);
        if (peak <= 0 || candidate.peekLast().rms > DECAY_RATIO * peak) return false;
        // It must already have been fading a little while ago. A held voice
        // or hum is level until it stops, then falls all at once; a string
        // fades the whole time.
        Frame earlier = null;
        for (Frame f : candidate) if (f.t <= nowMs - DECAY_LOOKBACK_MS) earlier = f;
        return earlier != null && earlier.rms <= EARLY_DECAY_RATIO * peak;
    }
}
