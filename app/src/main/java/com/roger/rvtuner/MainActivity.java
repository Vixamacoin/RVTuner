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

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;

/**
 * RVTuner - Roger's personal, offline guitar tuner. No ads, no accounts,
 * no internet, no premium anything.
 *
 * v2.0 screen (all original code and artwork, drawn here with Canvas):
 * a dark tuner face with an Auto toggle and a settings gear, the note and
 * octave large in the middle, a broad semicircular meter with white ticks,
 * the red/green lights on the arc and a long needle, the Hz and cents
 * under the pivot, and below that an original wooden headstock with the
 * six string buttons flanking it where the real tuners sit.
 *
 * Roger's requirements are unchanged underneath: his easier tuning
 * (78.91 / 105.33 / 140.59 / 187.68 / 236.45 / 315.63 Hz, see Tuning),
 * the string-only filter (talking and room noise never move the needle,
 * in chromatic mode too), the green middle light and beep when a string
 * settles in tune, and the stereo reference tone.
 *
 * v2.3 capo mode (Roger's ask): a big "Capo: Off/1/2/3/4" pill under
 * Auto (and the same picker in settings), remembered between opens.
 * With a capo set, tuning targets shift up that many semitones so the
 * tuner stops saying "tune down" just because the capo is on, and the
 * chord detector names the shape held (Am shape capo 2 = "A minor").
 * Capo Off is exactly the v2.2 behaviour; every other setting is as it was.
 *
 * v2.4 mascot (Roger's approved anime picture of himself, black t-shirt,
 * holding his little guitar): sits in the top-right corner under the gear,
 * gently bobbing/swaying like he is strumming along, and does a happy
 * bounce when a chord is named. Settings gear can hide him ("Show
 * mascot", default on, remembered). Pure decoration drawn from one small
 * bundled image — no effect on listening, tuning, capo or Talk.
 *
 * v2.5 bug-inspection fixes: Talk/beep/chromatic remembered like capo
 * and mascot; settings/capo dialogs scroll on small screens; recorder
 * open/start failures cannot crash the app and stopping the mic can no
 * longer leave a zombie thread; shared detector state is synchronised
 * across the audio/UI threads; detection timing uses a monotonic
 * clock; the voice guard waits for speech to really finish and TTS
 * missing-voice/null cases stay silent; a permanently denied
 * microphone sends Roger to Settings instead of a dead button; the
 * mascot only animates while the screen is resumed; chromatic string
 * buttons show standard A440 Hz. No feature or target changed.
 *
 * v2.6 standard-tuning mode (F-Droid prep, for other players): a
 * settings switch, "Standard tuning (A440)", remembered. Off is
 * Roger's easier tuning exactly as before; on, tuner targets, string
 * buttons, reference tone and chord naming all follow normal A440.
 * Capo, Talk, mascot and voice rejection are unchanged in both modes.
 *
 * v2.7 F-Droid release prep (Roger's decisions, Dec 23, 2026): new
 * users start in standard A440; existing installs keep their tuning
 * (a saved choice wins, an upgrade with none keeps Roger's easier
 * tuning — his own guitar is never silently retargeted). Steel/nylon
 * strings switch in settings, default steel (Roger's guitar); nylon
 * tunes the listening softer/warmer for classical players, voice
 * rejection unchanged. Settings gains an About section: "Made by
 * Roger Vixama", with "Sponsored by Primeflex Services LLC" as sponsor
 * only (plain text, no link, still offline — the only ad). Source is
 * GPL-3.0 for F-Droid.
 */
public class MainActivity extends Activity {

    private static final int SAMPLE_RATE = 44100;
    private static final int WINDOW = 4096;
    private static final int HOP = 1024;
    private static final int REQ_MIC = 7;

    private TunerView view;

    private volatile int selected = -1;       // -1 = auto-detect
    private volatile boolean chromatic = false;
    private volatile boolean beepOn = true;
    private volatile boolean talkOn = true;   // speak the chord name (v2.1, default on)
    private volatile int capo = 0;            // capo fret Off/1/2/3/4 (v2.3, default Off, remembered)
    private volatile boolean mascotOn = true; // Roger's guitar mascot (v2.4, default shown, remembered)
    private volatile boolean standardTuning = false; // standard A440 vs Roger's lowered tuning (v2.6; v2.7 new users start standard, upgrades keep theirs, remembered)
    private volatile boolean nylonStrings = false;   // nylon vs steel strings (v2.7, default steel, remembered)
    private Bitmap mascot;                    // decoded once in onCreate
    private volatile long mascotReactMs = 0;  // uptime when a chord was named (bounce)
    private TextToSpeech tts;
    private volatile boolean ttsReady = false;
    // Chord detector state (audio thread feeds the gate, UI shows banner).
    private final ChordDetector.Gate chordGate = new ChordDetector.Gate();
    private String lastSpokenChord = null;
    private long lastSpokenMs = 0;
    private volatile String shownChord = null;      // banner text
    private volatile long shownChordUntilMs = 0;
    private volatile boolean running = false;
    private volatile boolean resumed = false;  // mascot animates only while on screen (v2.5)
    private volatile boolean micPermanentlyDenied = false;  // send him to Settings (v2.5)
    private volatile boolean playingTone = false;
    private Thread audioThread;
    private AudioRecord recorder;
    private final ArrayDeque<Double> recent = new ArrayDeque<>();
    private final InTuneBeepGate beepGate = new InTuneBeepGate();
    private final StringSoundFilter stringFilter = new StringSoundFilter();
    private long lastValidMs = 0;

    // What the screen is showing (UI thread only).
    private Double cents = null;              // null = listening, needle idle
    private double heardHz = 0, targetHz = 0;
    private int shownString = -1, shownMidi = -1;
    private String message = null;            // one-off line, e.g. "Tap a string first"

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        capo = Tuning.clampCapo(getSharedPreferences("rvtuner", MODE_PRIVATE).getInt("capo", 0));
        chordGate.setCapo(capo);
        SharedPreferences prefs = getSharedPreferences("rvtuner", MODE_PRIVATE);
        mascotOn = prefs.getBoolean("mascot", true);
        // Talk/beep/chromatic remembered too (v2.5): they used to reset
        // to defaults whenever Android recreated the screen.
        talkOn = prefs.getBoolean("talk", true);
        beepOn = prefs.getBoolean("beep", true);
        chromatic = prefs.getBoolean("chromatic", false);
        // v2.7 default: new users start in standard A440, existing
        // installs keep their tuning. A saved choice always wins; an
        // upgrade with no saved choice (every pre-v2.7 install that
        // never touched the switch, Roger's included) keeps Roger's
        // easier tuning. "Existing" = the app was updated at least
        // once, or any setting was already saved. The resolved choice
        // is written back once so it is stable from then on.
        boolean upgradeInstall = !prefs.getAll().isEmpty() || wasUpdated();
        standardTuning = Tuning.resolveStandardTuning(
                prefs.contains("standard_tuning"),
                prefs.getBoolean("standard_tuning", false),
                upgradeInstall);
        if (!prefs.contains("standard_tuning"))
            prefs.edit().putBoolean("standard_tuning", standardTuning).apply();
        chordGate.setStandard(standardTuning);
        nylonStrings = prefs.getBoolean("nylon_strings", false);
        chordGate.setNylon(nylonStrings);
        int mascotId = getResources().getIdentifier("mascot", "drawable", getPackageName());
        if (mascotId != 0) mascot = BitmapFactory.decodeResource(getResources(), mascotId);
        view = new TunerView();
        view.setContentDescription("RVTuner guitar tuner");
        setContentView(view);
        tts = new TextToSpeech(this, status -> {
            TextToSpeech t = tts;
            if (status == TextToSpeech.SUCCESS && t != null && !isDestroyed()) {
                int lang = t.setLanguage(Locale.US);
                // Missing voice data: stay silent, banner still works.
                ttsReady = lang != TextToSpeech.LANG_MISSING_DATA
                        && lang != TextToSpeech.LANG_NOT_SUPPORTED;
            }
        });
        if (!hasMic()) requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
    }

    /** True when this install was updated at least once (not a fresh install). */
    private boolean wasUpdated() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.lastUpdateTime > info.firstInstallTime + 2000;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean hasMic() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (code == REQ_MIC) {
            if (hasMic()) { micPermanentlyDenied = false; startListening(); }
            else if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO))
                micPermanentlyDenied = true;   // "don't ask again": only Settings can undo it
            view.invalidate();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (hasMic()) { micPermanentlyDenied = false; startListening(); }
        view.invalidate();
    }

    @Override protected void onDestroy() {
        stopListening();
        ttsReady = false;
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        super.onDestroy();
    }

    @Override protected void onPause() {
        resumed = false;
        stopListening();
        super.onPause();
    }

    private int activeString() {
        return chromatic ? -1 : (selected >= 0 ? selected : shownString);
    }

    private void resetReading() {
        synchronized (recent) { recent.clear(); }
        beepGate.reset(); stringFilter.reset();
        cents = null; shownString = -1; shownMidi = -1; message = null;
        view.invalidate();
    }

    // ---------- Capo (v2.3) ----------
    /** Set the capo fret, remember it, and retarget tuner + chord detector. */
    private void setCapo(int fret) {
        capo = Tuning.clampCapo(fret);
        chordGate.setCapo(capo);
        getSharedPreferences("rvtuner", MODE_PRIVATE).edit().putInt("capo", capo).apply();
        resetReading();
    }

    /** Set standard A440 (true) or Roger's lowered tuning (false), remember it, retarget. */
    private void setStandardTuning(boolean standard) {
        standardTuning = standard;
        chordGate.setStandard(standard);
        getSharedPreferences("rvtuner", MODE_PRIVATE).edit()
                .putBoolean("standard_tuning", standard).apply();
        resetReading();
    }

    /** Set nylon (true) or steel (false) strings, remember it, retarget listening. */
    private void setNylonStrings(boolean nylon) {
        nylonStrings = nylon;
        chordGate.setNylon(nylon);
        stringFilter.reset();
        getSharedPreferences("rvtuner", MODE_PRIVATE).edit()
                .putBoolean("nylon_strings", nylon).apply();
        resetReading();
    }

    /**
     * Big tappable Off / 1 / 2 / 3 / 4 row, shared by the main-screen
     * capo pill's picker and the settings gear. The chosen fret is lime.
     */
    private LinearLayout makeCapoRow(final Runnable afterPick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final Button[] buttons = new Button[Tuning.MAX_CAPO + 1];
        final Runnable refresh = () -> {
            for (int i = 0; i < buttons.length; i++) {
                boolean on = i == capo;
                buttons[i].setBackgroundColor(on ? Color.rgb(166, 226, 46) : Color.rgb(45, 52, 70));
                buttons[i].setTextColor(on ? Color.rgb(20, 26, 8) : Color.WHITE);
            }
        };
        for (int i = 0; i <= Tuning.MAX_CAPO; i++) {
            final int fret = i;
            Button btn = new Button(this);
            btn.setText(Tuning.capoLabel(i));
            btn.setAllCaps(false);
            btn.setTextSize(18);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, dp(58), 1f);
            lp.setMargins(dp(3), dp(6), dp(3), dp(6));
            btn.setLayoutParams(lp);
            btn.setOnClickListener(v -> {
                setCapo(fret);
                refresh.run();
                if (afterPick != null) afterPick.run();
            });
            buttons[i] = btn;
            row.addView(btn);
        }
        refresh.run();
        return row;
    }

    /** Picker opened by tapping the "Capo:" pill on the main screen. */
    private void showCapoPicker() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Color.rgb(18, 21, 31));
        box.setPadding(dp(22), dp(18), dp(22), dp(14));

        TextView title = new TextView(this);
        title.setText("Capo on which fret?");
        title.setTextSize(20); title.setTextColor(Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(title);

        TextView note = new TextView(this);
        note.setText("Pick where your capo is. Chords are named by the shape you hold"
                + " (A minor shape, capo 2, still says \"A minor\"), and the tuning"
                + " targets move up so it will not say tune down. Off = no capo.");
        note.setTextSize(13); note.setTextColor(Color.rgb(160, 170, 188));
        note.setPadding(0, dp(8), 0, dp(4));
        box.addView(note);

        final AlertDialog[] holder = new AlertDialog[1];
        box.addView(makeCapoRow(() -> { if (holder[0] != null) holder[0].dismiss(); }));

        Button close = new Button(this);
        close.setText("Close");
        close.setAllCaps(false); close.setTextSize(16);
        close.setTextColor(Color.WHITE);
        close.setBackgroundColor(Color.rgb(45, 52, 70));
        box.addView(close);

        ScrollView scroll = new ScrollView(this); scroll.addView(box);
        holder[0] = new AlertDialog.Builder(this).setView(scroll).create();
        close.setOnClickListener(v -> holder[0].dismiss());
        holder[0].show();
    }

    // ---------- Settings ----------
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Color.rgb(18, 21, 31));
        box.setPadding(dp(22), dp(18), dp(22), dp(14));

        TextView title = new TextView(this);
        title.setText("RVTuner settings");
        title.setTextSize(20); title.setTextColor(Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(title);

        final Switch standardSwitch = new Switch(this);
        standardSwitch.setText("Standard tuning (A440)");
        standardSwitch.setTextSize(17); standardSwitch.setTextColor(Color.WHITE);
        standardSwitch.setChecked(standardTuning);
        standardSwitch.setPadding(0, dp(14), 0, dp(6));
        box.addView(standardSwitch);

        TextView standardNote = new TextView(this);
        standardNote.setText("On: normal guitar tuning, high E 329.63 Hz, for most players"
                + " (new users start here).\n"
                + "Off: Roger's easier tuning, high E 315.63 Hz, all strings matched."
                + " Tuner, chord names and reference tone follow this choice.");
        standardNote.setTextSize(13); standardNote.setTextColor(Color.rgb(160, 170, 188));
        box.addView(standardNote);

        final Switch nylonSwitch = new Switch(this);
        nylonSwitch.setText("Nylon strings (classical guitar)");
        nylonSwitch.setTextSize(17); nylonSwitch.setTextColor(Color.WHITE);
        nylonSwitch.setChecked(nylonStrings);
        nylonSwitch.setPadding(0, dp(14), 0, dp(6));
        box.addView(nylonSwitch);

        TextView nylonNote = new TextView(this);
        nylonNote.setText("Off: steel strings (most acoustic guitars, and Roger's).\n"
                + "On: nylon strings — listening turns softer and warmer for a"
                + " classical guitar. Talking and room noise are still filtered out.");
        nylonNote.setTextSize(13); nylonNote.setTextColor(Color.rgb(160, 170, 188));
        box.addView(nylonNote);
        nylonSwitch.setOnCheckedChangeListener((v, on) -> setNylonStrings(on));

        final Switch chrom = new Switch(this);
        chrom.setText("Chromatic (standard A440)");
        chrom.setTextSize(17); chrom.setTextColor(Color.WHITE);
        chrom.setChecked(chromatic);
        chrom.setPadding(0, dp(14), 0, dp(6));
        box.addView(chrom);

        TextView chromNote = new TextView(this);
        chromNote.setText("Off: the six guitar strings in the tuning chosen above.\n"
                + "On: any note at normal pitch. Still strings only — talking is filtered out either way.");
        chromNote.setTextSize(13); chromNote.setTextColor(Color.rgb(160, 170, 188));
        box.addView(chromNote);

        final Switch beep = new Switch(this);
        beep.setText("Beep when in tune");
        beep.setTextSize(17); beep.setTextColor(Color.WHITE);
        beep.setChecked(beepOn);
        beep.setPadding(0, dp(14), 0, dp(6));
        box.addView(beep);

        final Switch talk = new Switch(this);
        talk.setText("Talk: say the chord name");
        talk.setTextSize(17); talk.setTextColor(Color.WHITE);
        talk.setChecked(talkOn);
        talk.setPadding(0, dp(14), 0, dp(6));
        box.addView(talk);

        TextView talkNote = new TextView(this);
        talkNote.setText("Strum a full chord and RVTuner shows its name big on screen"
                + " and says it out loud. Turn this off for the written name only.");
        talkNote.setTextSize(13); talkNote.setTextColor(Color.rgb(160, 170, 188));
        box.addView(talkNote);
        talk.setOnCheckedChangeListener((v, on) -> {
            talkOn = on;
            getSharedPreferences("rvtuner", MODE_PRIVATE).edit().putBoolean("talk", on).apply();
        });

        final Switch mascotSwitch = new Switch(this);
        mascotSwitch.setText("Show mascot");
        mascotSwitch.setTextSize(17); mascotSwitch.setTextColor(Color.WHITE);
        mascotSwitch.setChecked(mascotOn);
        mascotSwitch.setPadding(0, dp(14), 0, dp(6));
        box.addView(mascotSwitch);

        TextView mascotNote = new TextView(this);
        mascotNote.setText("You with your guitar, top corner, strumming along."
                + " He bounces when a chord is named. Turn this off to hide him.");
        mascotNote.setTextSize(13); mascotNote.setTextColor(Color.rgb(160, 170, 188));
        box.addView(mascotNote);
        mascotSwitch.setOnCheckedChangeListener((v, on) -> {
            mascotOn = on;
            getSharedPreferences("rvtuner", MODE_PRIVATE).edit().putBoolean("mascot", on).apply();
            view.invalidate();
        });

        TextView capoTitle = new TextView(this);
        capoTitle.setText("Capo (fret)");
        capoTitle.setTextSize(17); capoTitle.setTextColor(Color.WHITE);
        capoTitle.setPadding(0, dp(14), 0, dp(2));
        box.addView(capoTitle);

        TextView capoNote = new TextView(this);
        capoNote.setText("Where your capo is: Off, 1, 2, 3 or 4. Chords are named by"
                + " the shape you hold, and tuning targets move up with the capo."
                + " Remembered when you reopen the app.");
        capoNote.setTextSize(13); capoNote.setTextColor(Color.rgb(160, 170, 188));
        box.addView(capoNote);
        box.addView(makeCapoRow(null));

        TextView aboutTitle = new TextView(this);
        aboutTitle.setText("About");
        aboutTitle.setTextSize(17); aboutTitle.setTextColor(Color.WHITE);
        aboutTitle.setTypeface(Typeface.DEFAULT_BOLD);
        aboutTitle.setPadding(0, dp(16), 0, dp(2));
        box.addView(aboutTitle);

        TextView about = new TextView(this);
        about.setText("RVTuner — a guitar tuner that talks.\n"
                + "Made by Roger Vixama.\n"
                + "Sponsored by Primeflex Services LLC\n\n"
                + "Free and open source (GPL-3.0). Offline, no accounts,"
                + " no tracking. Nothing is recorded or sent anywhere.");
        about.setTextSize(13); about.setTextColor(Color.rgb(160, 170, 188));
        box.addView(about);

        final TextView info = new TextView(this);
        final Runnable refreshInfo = () -> info.setText(standardTuning
                ? "Standard tuning: E2 82.41   A2 110.00   D3 146.83\n"
                        + "G3 196.00   B3 246.94   E4 329.63 Hz"
                : "Roger's tuning: E2 78.91   A2 105.33   D3 140.59\n"
                        + "G3 187.68   B3 236.45   E4 315.63 Hz");
        refreshInfo.run();
        info.setTextSize(13); info.setTextColor(Color.rgb(160, 170, 188));
        info.setPadding(0, dp(10), 0, dp(8));
        box.addView(info);

        Button close = new Button(this);
        close.setText("Close");
        close.setAllCaps(false); close.setTextSize(16);
        close.setTextColor(Color.WHITE);
        close.setBackgroundColor(Color.rgb(45, 52, 70));
        box.addView(close);

        ScrollView scroll = new ScrollView(this); scroll.addView(box);
        final AlertDialog dialog = new AlertDialog.Builder(this).setView(scroll).create();
        standardSwitch.setOnCheckedChangeListener((v, on) -> {
            setStandardTuning(on);
            refreshInfo.run();
        });
        chrom.setOnCheckedChangeListener((v, on) -> {
            chromatic = on;
            getSharedPreferences("rvtuner", MODE_PRIVATE).edit().putBoolean("chromatic", on).apply();
            if (on) selected = -1;
            resetReading();
        });
        beep.setOnCheckedChangeListener((v, on) -> {
            beepOn = on;
            getSharedPreferences("rvtuner", MODE_PRIVATE).edit().putBoolean("beep", on).apply();
        });

        close.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    // ---------- Audio in ----------
    private synchronized void startListening() {
        if (running || !hasMic()) return;
        int min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int buf = Math.max(min, WINDOW * 4);
        // Some phones throw instead of reporting an uninitialised recorder
        // (unsupported source/rate): never let that crash the app (v2.5).
        recorder = openRecorder(MediaRecorder.AudioSource.UNPROCESSED, buf);
        if (recorder == null) recorder = openRecorder(MediaRecorder.AudioSource.MIC, buf);
        if (recorder == null) {
            message = "Could not open the microphone";
            view.invalidate();
            return;
        }
        try {
            recorder.startRecording();
        } catch (RuntimeException e) {
            recorder.release();
            recorder = null;
            message = "Could not open the microphone";
            view.invalidate();
            return;
        }
        running = true;
        final AudioRecord rec = recorder;
        audioThread = new Thread(() -> audioLoop(rec), "rvtuner-mic");
        audioThread.start();
    }

    /** One recorder attempt; null if the phone refuses this source. */
    private AudioRecord openRecorder(int source, int buf) {
        try {
            AudioRecord r = new AudioRecord(source, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, buf);
            if (r.getState() == AudioRecord.STATE_INITIALIZED) return r;
            r.release();
        } catch (RuntimeException ignored) {
            // SecurityException included: permission was revoked under us.
        }
        return null;
    }

    private synchronized void stopListening() {
        running = false;
        // Stop the recorder first so a blocked read() returns at once,
        // then join: the old order could time out and leave a zombie
        // thread reading the next session's recorder (v2.5).
        if (recorder != null) {
            try { recorder.stop(); } catch (Exception ignored) {}
        }
        if (audioThread != null) { try { audioThread.join(400); } catch (InterruptedException ignored) {} audioThread = null; }
        if (recorder != null) {
            recorder.release();
            recorder = null;
        }
    }

    private void audioLoop(AudioRecord rec) {
        short[] chunk = new short[HOP];
        float[] window = new float[WINDOW];
        int filled = 0;
        while (running && recorder == rec) {
            int n = rec.read(chunk, 0, HOP);
            if (n <= 0) continue;
            if (filled + n > WINDOW) {
                int keep = WINDOW - n;
                System.arraycopy(window, filled - keep, window, 0, keep);
                filled = keep;
            }
            for (int i = 0; i < n; i++) window[filled + i] = chunk[i] / 32768f;
            filled += n;
            if (filled < WINDOW || playingTone) continue;

            detectChord(window.clone());
            PitchDetector.Result r = PitchDetector.detect(window.clone(), SAMPLE_RATE);
            final long now = SystemClock.uptimeMillis();   // monotonic: wall-clock changes cannot stall proof
            // Strings only, guitar and chromatic alike: talking, singing and
            // room noise are filtered out here (see StringSoundFilter) and
            // never move the needle. Chromatic just drops the tapped-string
            // restriction; the string-shaped checks all still apply.
            if (r == null || !stringFilter.accept(r, now, chromatic ? -1 : selected,
                    chromatic ? 0 : capo, standardTuning, nylonStrings)) {
                if (now - lastValidMs > 1500 && lastValidMs != 0) {
                    lastValidMs = 0;
                    synchronized (recent) { recent.clear(); }
                    runOnUiThread(this::showWaiting);
                }
                continue;
            }
            lastValidMs = now;
            ArrayList<Double> sorted;
            synchronized (recent) {
                if (stringFilter.justLocked()) recent.clear();   // a new string, not the old one
                // Median of the last few readings steadies the needle without making it lazy.
                recent.addLast(r.hz);
                while (recent.size() > 5) recent.removeFirst();
                sorted = new ArrayList<>(recent);
            }
            Collections.sort(sorted);
            final double hz = sorted.get(sorted.size() / 2);
            runOnUiThread(() -> showPitch(hz));
        }
    }

    /**
     * Full-chord detector (v2.2): runs alongside the tuner, unchanged.
     * The gate only believes a chord after a clear strum onset from
     * relative quiet plus ~680 ms of sustained, fading, same-name proof,
     * so talking, TV, room noise and single plucked strings never pop up
     * or speak (v2.1 named chords from Roger's voice; fixed here). A
     * confirmed chord pops up in writing and, if Talk is on, is spoken.
     * Detection pauses while our own tone/beep/voice plays, so the phone
     * cannot hear itself; the gate resets across that pause.
     */
    private void detectChord(float[] window) {
        if (playingTone) { chordGate.reset(); return; }
        long now = SystemClock.uptimeMillis();
        ChordDetector.Result c = chordGate.feed(window, SAMPLE_RATE, now);
        if (c == null) return;
        shownChord = c.name;
        shownChordUntilMs = now + 4500;
        mascotReactMs = SystemClock.uptimeMillis();   // mascot bounce, synced with banner/voice
        runOnUiThread(() -> view.invalidate());
        boolean fresh = !c.name.equals(lastSpokenChord) || now - lastSpokenMs > 8000;
        TextToSpeech t = tts;
        if (talkOn && ttsReady && fresh && t != null) {
            lastSpokenChord = c.name;
            lastSpokenMs = now;
            // Pause listening briefly so the voice is not heard as a chord.
            playingTone = true;
            t.speak(c.name, TextToSpeech.QUEUE_FLUSH, null, "rvtuner-chord");
            new Thread(() -> {
                try {
                    Thread.sleep(1600);
                    // Slow voice? Keep the guard up until it really
                    // finishes (capped), so the tail is never heard.
                    long waited = 0;
                    while (waited < 4000 && t.isSpeaking()) { Thread.sleep(200); waited += 200; }
                } catch (Exception ignored) {}
                synchronized (recent) { recent.clear(); }
                playingTone = false;
            }, "rvtuner-voice-guard").start();
        }
    }

    private void showWaiting() {
        beepGate.reset();   // silence: the next pluck may beep again
        cents = null; shownString = -1; shownMidi = -1;
        view.invalidate();
    }

    private void showPitch(double hz) {
        if (playingTone) return;   // freeze the display while our own sound plays
        message = null;
        heardHz = hz;
        int gateId;
        if (chromatic) {
            shownMidi = TunerUi.nearestMidi(hz);
            shownString = -1;
            targetHz = TunerUi.midiHz(shownMidi);
            gateId = 100 + shownMidi;          // beep gate keys on the note
        } else {
            shownString = selected >= 0 ? selected : Tuning.nearestString(hz, capo, standardTuning);
            shownMidi = -1;
            targetHz = Tuning.freq(shownString, capo, standardTuning);
            gateId = shownString;
        }
        cents = PitchDetector.centsBetween(hz, targetHz);
        view.invalidate();
        if (beepGate.update(gateId, cents, SystemClock.uptimeMillis()) && beepOn) playBeep();
    }

    // ---------- In-tune beep ----------
    /** One short beep when a string has settled exactly on its target. */
    private void playBeep() {
        if (playingTone) return;
        // Set before the thread starts: the microphone loop skips detection
        // while this is true, so the phone cannot hear its own beep and
        // chase it or beep again.
        playingTone = true;
        new Thread(() -> {
            try {
                int total = SAMPLE_RATE / 4;   // 250 ms
                short[] pcm = new short[total];
                for (int i = 0; i < total; i++) {
                    double t = (double) i / SAMPLE_RATE;
                    // Soft attack and release so it beeps, not clicks.
                    double env = Math.min(1, t * 100) * Math.min(1, (0.25 - t) * 40);
                    pcm[i] = (short) (Math.sin(2 * Math.PI * 880.0 * t) * env * 22000);
                }
                AudioTrack track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        .setAudioFormat(new AudioFormat.Builder().setSampleRate(SAMPLE_RATE)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(pcm.length * 2)
                        .setTransferMode(AudioTrack.MODE_STATIC).build();
                track.write(pcm, 0, pcm.length);
                track.play();
                Thread.sleep(400);   // beep plus a short guard before listening again
                track.release();
            } catch (Exception ignored) {
            } finally {
                synchronized (recent) { recent.clear(); }
                playingTone = false;
            }
        }, "rvtuner-beep").start();
    }

    // ---------- Reference tone ----------
    /** The correct tone, in true stereo (see ReferenceTone). */
    private void playTone(final double hz) {
        if (playingTone) return;
        // Set before the thread starts: detection stays paused for the
        // whole tone, so the phone never chases its own sound.
        playingTone = true;
        new Thread(() -> {
            try {
                short[] pcm = ReferenceTone.renderStereo(hz, SAMPLE_RATE);   // interleaved L,R
                AudioTrack track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                        .setAudioFormat(new AudioFormat.Builder().setSampleRate(SAMPLE_RATE)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                        .setBufferSizeInBytes(pcm.length * 2)
                        .setTransferMode(AudioTrack.MODE_STATIC).build();
                track.write(pcm, 0, pcm.length);
                track.play();
                Thread.sleep(Math.round(ReferenceTone.SECONDS * 1000) + 250);
                track.release();
            } catch (Exception ignored) {
            } finally {
                synchronized (recent) { recent.clear(); }
                playingTone = false;
            }
        }, "rvtuner-tone").start();
    }

    // =====================================================================
    // The screen. One custom view, drawn in design units (400 wide, see
    // TunerUi) and scaled to the phone, so the meter, headstock and buttons
    // keep their proportions on the Galaxy and nothing overlaps.
    // =====================================================================
    class TunerView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private double needleCents = 0;    // eased toward the reading

        TunerView() { super(MainActivity.this); }

        static final int BG     = 0xFF0A0C13;
        static final int PANEL  = 0xFF1B2030;
        static final int EDGE   = 0xFF39425A;
        static final int GREY   = 0xFF9AA4B8;
        static final int FAINT  = 0xFF5B6579;
        static final int LIME   = 0xFFA6E22E;
        static final int GREEN  = 0xFF3CE078;
        static final int AMBER  = 0xFFFFC94D;
        static final int RED    = 0xFFFF4B3E;
        static final int BLUE   = 0xFF60A5FA;

        private float d;        // pixels per design unit
        private float hu;       // height in design units

        private void text(Canvas cv, String s, float x, float y, float size, int color, boolean bold) {
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            p.setTextSize(size * d);
            p.setColor(color);
            cv.drawText(s, x * d, y * d, p);
        }

        private void line(Canvas cv, float x1, float y1, float x2, float y2, float w, int color) {
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(w * d);
            p.setColor(color);
            cv.drawLine(x1 * d, y1 * d, x2 * d, y2 * d, p);
        }

        private void circle(Canvas cv, float x, float y, float r, int fill, int edge, float edgeW) {
            p.setShader(null);
            if (fill != 0) {
                p.setStyle(Paint.Style.FILL); p.setColor(fill);
                cv.drawCircle(x * d, y * d, r * d, p);
            }
            if (edge != 0) {
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(edgeW * d); p.setColor(edge);
                cv.drawCircle(x * d, y * d, r * d, p);
            }
        }

        @Override protected void onDraw(Canvas cv) {
            d = getWidth() / TunerUi.DESIGN_W;
            hu = getHeight() / d;
            cv.drawColor(BG);
            // Ease the needle toward the reading (or back to rest) so it
            // sweeps like a real needle instead of jumping frame to frame.
            double want = cents == null ? 0 : Math.max(-50, Math.min(50, cents));
            needleCents += (want - needleCents) * 0.32;
            if (Math.abs(want - needleCents) > 0.05) postInvalidateOnAnimation();

            drawTopBar(cv);
            drawNote(cv);
            drawMeter(cv);
            drawReadout(cv);
            drawChordBanner(cv);
            float bottom = hu - 86f;
            drawHeadstock(cv, TunerUi.HEAD_TOP, bottom);
            drawStringButtons(cv, TunerUi.HEAD_TOP, bottom - 44f);
            drawToneButton(cv);
            drawMascot(cv);   // last: his bounce plays over the banner's corner
        }

        /**
         * Roger's mascot (v2.4): top-right corner under the gear, clear of
         * Auto/capo (left), the note and meter (centre) and every button.
         * Idle he gently bobs and sways like he is strumming along; when a
         * chord is named he does one happy bounce with the banner/voice.
         * Redraws at ~20 fps only while on screen — when the app is
         * backgrounded onDraw stops being called, so the animation pauses
         * by itself and never touches the microphone thread.
         */
        private void drawMascot(Canvas cv) {
            if (!mascotOn || mascot == null) return;
            long now = SystemClock.uptimeMillis();
            double phase = now / 1600.0 * 2 * Math.PI;          // slow strum-along loop
            float bobY = (float) Math.sin(phase) * 2.2f;
            float sway = (float) Math.sin(phase + 0.6) * 2.0f;  // degrees
            float scale = 1f + (float) Math.sin(phase) * 0.012f;
            long sinceReact = now - mascotReactMs;
            if (mascotReactMs != 0 && sinceReact >= 0 && sinceReact < 750) {
                double t = sinceReact / 750.0;
                double bounce = Math.sin(t * Math.PI);
                bobY -= (float) (16 * bounce);
                scale += (float) (0.16 * bounce);
                sway += (float) (Math.sin(t * 2 * Math.PI) * 4);
            }
            float w = 84f, h = w * mascot.getHeight() / mascot.getWidth();
            float cx = 346f, top = 66f + bobY;
            cv.save();
            cv.translate(cx * d, (top + h) * d);                // pivot at his feet
            cv.rotate(sway);
            cv.scale(scale, scale);
            p.setShader(null); p.setStyle(Paint.Style.FILL);
            p.setFilterBitmap(true); p.setAlpha(255);
            cv.drawBitmap(mascot, null,
                    new RectF(-w / 2 * d, -h * d, w / 2 * d, 0), p);
            cv.restore();
            if (resumed) postInvalidateDelayed(50);             // ~20 fps, only while on screen
        }

        // ----- top: Auto toggle, name, gear -----
        private void drawTopBar(Canvas cv) {
            boolean auto = !chromatic && selected < 0;
            RectF pill = new RectF(14 * d, 15 * d, 108 * d, 53 * d);
            p.setShader(null); p.setStyle(Paint.Style.FILL);
            p.setColor(auto ? 0xFF233018 : PANEL);
            cv.drawRoundRect(pill, 19 * d, 19 * d, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.4f * d);
            p.setColor(auto ? LIME : EDGE);
            cv.drawRoundRect(pill, 19 * d, 19 * d, p);
            circle(cv, 34, 34, 6, auto ? LIME : FAINT, 0, 0);
            text(cv, "Auto", 71, 41, 17, auto ? Color.WHITE : GREY, true);

            // Capo pill (v2.3), under Auto: always shows the fret set,
            // tap it for the big Off/1/2/3/4 picker.
            RectF capoPill = new RectF(14 * d, 62 * d, 126 * d, 100 * d);
            p.setShader(null); p.setStyle(Paint.Style.FILL);
            p.setColor(capo > 0 ? 0xFF233018 : PANEL);
            cv.drawRoundRect(capoPill, 19 * d, 19 * d, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.4f * d);
            p.setColor(capo > 0 ? LIME : EDGE);
            cv.drawRoundRect(capoPill, 19 * d, 19 * d, p);
            circle(cv, 34, 81, 6, capo > 0 ? LIME : FAINT, 0, 0);
            text(cv, "Capo: " + Tuning.capoLabel(capo), 82, 87, 15,
                    capo > 0 ? Color.WHITE : GREY, true);

            text(cv, "RVTuner", 200, 37, 22, Color.WHITE, true);
            text(cv, "Sponsored by Primeflex Services LLC", 200, 60, 10f, BLUE, false);

            // Settings gear, drawn: teeth, ring, hole.
            float gx = 364, gy = 34;
            circle(cv, gx, gy, 20, PANEL, EDGE, 1.4f);
            for (int i = 0; i < 8; i++) {
                double a = Math.toRadians(i * 45);
                line(cv, gx + (float) Math.cos(a) * 8, gy + (float) Math.sin(a) * 8,
                         gx + (float) Math.cos(a) * 13, gy + (float) Math.sin(a) * 13, 4.4f, GREY);
            }
            circle(cv, gx, gy, 9.5f, GREY, 0, 0);
            circle(cv, gx, gy, 4.2f, PANEL, 0, 0);
        }

        private int pitchColor() {
            if (cents == null) return Color.WHITE;
            double a = Math.abs(cents);
            return a <= 5 ? GREEN : a <= 15 ? AMBER : RED;
        }

        private String noteText() {
            if (chromatic) return shownMidi >= 0 ? TunerUi.noteName(shownMidi) : "—";
            int s = activeString();
            return s >= 0 ? TunerUi.STRING_NOTES[s] : "—";
        }

        private int currentMidi() {
            if (chromatic) return shownMidi;
            int s = activeString();
            return s >= 0 ? TunerUi.STRING_MIDI[s] : -1;
        }

        private void drawNote(Canvas cv) {
            text(cv, noteText(), 200, 152, 78, pitchColor(), true);
        }

        // ----- the semicircular meter -----
        private float[] polar(float cx, float cy, float r, double centsValue) {
            double a = Math.toRadians(TunerUi.angleForCents(centsValue));
            return new float[]{cx + (float) Math.sin(a) * r, cy - (float) Math.cos(a) * r};
        }

        private void drawMeter(Canvas cv) {
            float cx = 200, cy = TunerUi.METER_CY, r = TunerUi.METER_R;
            RectF arc = new RectF((cx - r) * d, (cy - r) * d, (cx + r) * d, (cy + r) * d);
            p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(1.6f * d); p.setColor(0xFF2A3147);
            cv.drawArc(arc, 182, 176, false, p);
            // Green in-tune zone at the top of the arc (+/-5 cents).
            p.setStrokeWidth(5f * d); p.setColor(cents != null && Math.abs(cents) <= 5 ? GREEN : 0xFF1E5B3A);
            float half = (float) (5.0 / TunerUi.SCALE_CENTS * TunerUi.SCALE_DEGREES);
            cv.drawArc(arc, 270 - half, half * 2, false, p);

            // White radial ticks every 2 cents, longer every 10.
            for (int c = -50; c <= 50; c += 2) {
                boolean major = c % 10 == 0;
                float len = c == 0 ? 26 : major ? 19 : 10;
                float[] a = polar(cx, cy, r - len, c), b = polar(cx, cy, r - 4, c);
                line(cv, a[0], a[1], b[0], b[1], c == 0 ? 3.2f : major ? 2.2f : 1.2f,
                        c == 0 ? GREEN : major ? Color.WHITE : 0xFF7C869C);
            }

            drawLights(cv, cx, cy);

            // Neighbouring semitones at the ends of the arc.
            int midi = currentMidi();
            if (midi >= 0) {
                text(cv, TunerUi.noteName(midi - 1), 36, cy + 30, 17, GREY, true);
                text(cv, TunerUi.noteName(midi + 1), 364, cy + 30, 17, GREY, true);
            }
            text(cv, "flat", 36, cy + 50, 11, FAINT, false);
            text(cv, "sharp", 364, cy + 50, 11, FAINT, false);

            // Long tapered needle from a centre ring. Grey at rest.
            int color = cents == null ? 0xFF6B7589 : pitchColor();
            double a = Math.toRadians(TunerUi.angleForCents(needleCents));
            float sx = (float) Math.sin(a), sy = -(float) Math.cos(a);
            float px = -sy, py = sx;                       // across the needle
            float len = r - 18, tail = 20, hw = 4.6f;
            Path needle = new Path();
            needle.moveTo((cx + sx * len) * d, (cy + sy * len) * d);
            needle.lineTo((cx + px * hw) * d, (cy + py * hw) * d);
            needle.lineTo((cx - sx * tail) * d, (cy - sy * tail) * d);
            needle.lineTo((cx - px * hw) * d, (cy - py * hw) * d);
            needle.close();
            p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(color);
            cv.drawPath(needle, p);
            circle(cv, cx, cy, 17, 0xFF121624, 0xFF4A546E, 2.2f);
            circle(cv, cx, cy, 6.5f, color, 0, 0);
        }

        /**
         * Roger's red/green lights, now on the arc itself (logic in
         * MeterLights): reds walk in from the flat or sharp side as the
         * string gets closer, and the big green light at the top comes on
         * only in tune, with the beep.
         */
        private void drawLights(Canvas cv, float cx, float cy) {
            int active = cents == null ? -1 : MeterLights.activeIndex(cents);
            for (int i = 0; i < MeterLights.COUNT; i++) {
                float[] xy = polar(cx, cy, TunerUi.METER_R - 42, TunerUi.LIGHT_CENTS[i]);
                boolean center = i == MeterLights.CENTER;
                boolean lit = cents != null && MeterLights.isLit(i, cents);
                float r = center ? 9.5f : 6.5f;
                if (lit) circle(cv, xy[0], xy[1], r * 1.9f,
                        center ? 0x553CE078 : i == active ? 0x55FF4B3E : 0x2BFF4B3E, 0, 0);
                circle(cv, xy[0], xy[1], r,
                        lit ? (center ? GREEN : i == active ? RED : 0xFFC23A30)
                            : (center ? 0xFF173B28 : 0xFF3A2226),
                        lit ? Color.WHITE : 0xFF39425A, 1.2f);
            }
        }

        private void drawReadout(Canvas cv) {
            float cy = TunerUi.METER_CY;
            String big, small;
            int color = Color.WHITE;
            if (!hasMic()) {
                big = "Microphone is off";
                small = "RVTuner needs it to hear your guitar";
            } else if (cents != null) {
                color = pitchColor();
                big = Math.abs(cents) <= 5 ? "In tune ✓"
                        : String.format(Locale.US, "%s  %.0f cents %s",
                                cents < 0 ? "Tune up ↑" : "Tune down ↓",
                                Math.abs(cents), cents < 0 ? "flat" : "sharp");
                small = !chromatic && capo > 0
                        ? String.format(Locale.US, "%.1f Hz   •   target %.2f Hz   •   Capo %d",
                                heardHz, targetHz, capo)
                        : String.format(Locale.US, "%.1f Hz   •   target %.2f Hz", heardHz, targetHz);
            } else if (message != null) {
                big = message;
                small = "Pluck one string, close to the phone";
            } else if (chromatic) {
                big = "Pluck one string";
                small = "Chromatic  •  standard A440  •  strings only";
            } else if (selected >= 0) {
                big = "Pluck string " + TunerUi.STRING_NUMBERS[selected] + "  •  " + TunerUi.STRING_NOTES[selected];
                small = String.format(Locale.US, "Target %.2f Hz  •  close to the phone%s",
                        Tuning.freq(selected, capo, standardTuning), capo > 0 ? "  •  Capo " + capo : "");
            } else {
                big = "Pluck one string";
                small = capo > 0
                        ? String.format(Locale.US, "Capo %d  •  high E sounds %.2f Hz  •  strings only",
                                capo, Tuning.freq(5, capo, standardTuning))
                        : standardTuning
                                ? "Standard tuning  •  high E 329.63 Hz  •  strings only"
                                : "Your tuning  •  high E 315.63 Hz  •  strings only";
            }
            text(cv, big, 200, cy + 46, 19, color, true);
            text(cv, small, 200, cy + 70, 13.5f, GREY, false);
        }

        /** Big written pop-up naming the strummed chord (v2.1). */
        private void drawChordBanner(Canvas cv) {
            if (shownChord == null || SystemClock.uptimeMillis() > shownChordUntilMs) return;
            RectF box = new RectF(24 * d, 72 * d, 376 * d, 168 * d);
            p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(0xF21B2030);
            cv.drawRoundRect(box, 22 * d, 22 * d, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3f * d); p.setColor(LIME);
            cv.drawRoundRect(box, 22 * d, 22 * d, p);
            // With the mascot in the top-right corner the banner text
            // shifts left, and long names ("F# minor") step down a size,
            // so he never covers the last letter.
            float bannerCx = mascotOn && mascot != null ? 178 : 200;
            text(cv, capo > 0 ? "You strummed  •  Capo " + capo + "  (shape)" : "You strummed",
                    bannerCx, 104, 17, GREY, false);
            text(cv, shownChord, bannerCx, 152, shownChord.length() > 7 ? 44 : 52, Color.WHITE, true);
            postInvalidateDelayed(400);
        }

        // ----- original wooden headstock, drawn from scratch -----
        private void drawHeadstock(Canvas cv, float top, float bottom) {
            float cx = 200, hb = bottom - 44f;      // nut line
            // Fretboard below the nut.
            Path board = new Path();
            board.moveTo((cx - 43) * d, hb * d); board.lineTo((cx + 43) * d, hb * d);
            board.lineTo((cx + 48) * d, bottom * d); board.lineTo((cx - 48) * d, bottom * d);
            board.close();
            p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(0xFF2B1B12);
            cv.drawPath(board, p);
            line(cv, cx - 45, hb + 24, cx + 45, hb + 24, 2.4f, 0xFFB9C0CC);   // first fret

            // Headstock shape: broad curved top, waist, in to the nut.
            Path head = new Path();
            head.moveTo((cx - 43) * d, hb * d);
            head.cubicTo((cx - 50) * d, (hb - 62) * d, (cx - 65) * d, (top + 100) * d, (cx - 61) * d, (top + 50) * d);
            head.cubicTo((cx - 58) * d, (top + 12) * d, (cx - 30) * d, top * d, cx * d, (top + 4) * d);
            head.cubicTo((cx + 30) * d, top * d, (cx + 58) * d, (top + 12) * d, (cx + 61) * d, (top + 50) * d);
            head.cubicTo((cx + 65) * d, (top + 100) * d, (cx + 50) * d, (hb - 62) * d, (cx + 43) * d, hb * d);
            head.close();
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient((cx - 65) * d, 0, (cx + 65) * d, 0,
                    new int[]{0xFF6B3E20, 0xFFA96F3B, 0xFFC0874C, 0xFF8A5529, 0xFF5E351B},
                    new float[]{0f, 0.32f, 0.52f, 0.78f, 1f}, Shader.TileMode.CLAMP));
            cv.drawPath(head, p);
            p.setShader(null);

            // Wood grain: long wavy streaks, clipped to the headstock.
            cv.save();
            cv.clipPath(head);
            int[] grain = {0x33502A12, 0x2B7A4A22, 0x26E0AA6E, 0x33502A12, 0x22E0AA6E,
                           0x2B5E351B, 0x33502A12, 0x26E0AA6E, 0x2B7A4A22};
            for (int i = 0; i < grain.length; i++) {
                float x = cx - 52 + i * 13;
                float sway = (i % 2 == 0 ? 5 : -5);
                Path g = new Path();
                g.moveTo(x * d, (top - 6) * d);
                g.cubicTo((x + sway) * d, (top + 70) * d, (x - sway) * d, (hb - 80) * d, (x + sway / 2) * d, (hb + 4) * d);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth((i % 3 == 0 ? 3.4f : 1.8f) * d);
                p.setColor(grain[i]);
                cv.drawPath(g, p);
            }
            // Soft light down the middle, shade at the edges.
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient((cx - 65) * d, 0, (cx + 65) * d, 0,
                    new int[]{0x55000000, 0x00000000, 0x18FFFFFF, 0x00000000, 0x55000000},
                    new float[]{0f, 0.25f, 0.5f, 0.75f, 1f}, Shader.TileMode.CLAMP));
            cv.drawRect((cx - 66) * d, top * d, (cx + 66) * d, hb * d, p);
            p.setShader(null);
            cv.restore();
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.6f * d); p.setColor(0xFF3A2110);
            cv.drawPath(head, p);

            // Small gold RV inlay near the top (Roger's own mark).
            p.setStyle(Paint.Style.FILL); p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC));
            p.setTextSize(23 * d); p.setColor(0xFFE8C87E);
            cv.drawText("RV", cx * d, (top + 40) * d, p);
            p.setTypeface(Typeface.DEFAULT);

            // Truss-rod cover above the nut.
            Path cover = new Path();
            cover.moveTo(cx * d, (hb - 38) * d);
            cover.cubicTo((cx + 13) * d, (hb - 38) * d, (cx + 12) * d, (hb - 10) * d, (cx + 9) * d, hb * d);
            cover.lineTo((cx - 9) * d, hb * d);
            cover.cubicTo((cx - 12) * d, (hb - 10) * d, (cx - 13) * d, (hb - 38) * d, cx * d, (hb - 38) * d);
            cover.close();
            p.setStyle(Paint.Style.FILL); p.setColor(0xFF1C1410);
            cv.drawPath(cover, p);

            // Tuner paddles and shafts, three a side.
            for (int row = 0; row < 3; row++) {
                float y = TunerUi.rowY(top, hb, row);
                for (int side = -1; side <= 1; side += 2) {
                    line(cv, cx + side * 40, y, cx + side * 80, y, 5f, 0xFF8E97A6);
                    RectF paddle = new RectF(
                            (cx + side * 80 - (side < 0 ? 22 : 0)) * d, (y - 10) * d,
                            (cx + side * 80 + (side < 0 ? 0 : 22)) * d, (y + 10) * d);
                    p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(0xFFD8DEE8);
                    cv.drawRoundRect(paddle, 9 * d, 9 * d, p);
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.3f * d); p.setColor(0xFF7C869C);
                    cv.drawRoundRect(paddle, 9 * d, 9 * d, p);
                }
            }

            // Strings: nut slot to its own post, then on down the fretboard.
            // Low E A D to the left posts (bottom, middle, top), G B E right.
            float[] slot = {-35, -21, -7, 7, 21, 35};
            int[] postRow = {2, 1, 0, 0, 1, 2};
            float[] widths = {2.6f, 2.2f, 1.9f, 1.5f, 1.2f, 1.0f};
            int active = activeString();
            for (int i = 0; i < 6; i++) {
                float postX = cx + (i < 3 ? -40 : 40);
                float postY = TunerUi.rowY(top, hb, postRow[i]);
                int color = i == active && cents != null ? pitchColor()
                        : i < 4 ? 0xFFD9B078 : 0xFFDDE3EC;
                line(cv, cx + slot[i], hb, postX, postY, widths[i], color);
                line(cv, cx + slot[i], hb, cx + slot[i] * 1.08f, bottom, widths[i], color);
            }

            // Cream nut, then the metal posts on top of the strings.
            p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(0xFFF0E6D2);
            cv.drawRect((cx - 44) * d, (hb - 3) * d, (cx + 44) * d, (hb + 4) * d, p);
            for (int row = 0; row < 3; row++) {
                float y = TunerUi.rowY(top, hb, row);
                for (int side = -1; side <= 1; side += 2) {
                    circle(cv, cx + side * 40, y, 11, 0xFFC7CEDA, 0xFF6E7789, 1.4f);
                    circle(cv, cx + side * 40, y, 5.5f, 0xFF7C869C, 0xFF4A546E, 1f);
                    circle(cv, cx + side * 40 - 2, y - 2, 1.8f, 0xFFFFFFFF, 0, 0);
                }
            }
        }

        private void drawStringButtons(Canvas cv, float top, float hb) {
            int active = activeString();
            for (int row = 0; row < 3; row++) {
                float y = TunerUi.rowY(top, hb, row);
                drawButton(cv, TunerUi.BUTTON_X, y, TunerUi.LEFT_BUTTONS[row], active);
                drawButton(cv, TunerUi.DESIGN_W - TunerUi.BUTTON_X, y, TunerUi.RIGHT_BUTTONS[row], active);
            }
        }

        private void drawButton(Canvas cv, float x, float y, int i, int active) {
            boolean on = i == active;
            float r = on ? TunerUi.BUTTON_R_ACTIVE : TunerUi.BUTTON_R;
            if (on) circle(cv, x, y, r + 7, 0x33A6E22E, 0, 0);
            circle(cv, x, y + 2, r, 0x66000000, 0, 0);                    // shadow
            circle(cv, x, y, r, on ? LIME : PANEL, on ? 0xFFD6F58A : EDGE, 1.6f);
            int ink = on ? 0xFF141A08 : Color.WHITE;
            text(cv, TunerUi.STRING_NOTES[i], x, y + 4, on ? 23 : 20, ink, true);
            text(cv, String.format(Locale.US, "%.2f",
                    chromatic ? TunerUi.midiHz(TunerUi.STRING_MIDI[i]) : Tuning.freq(i, capo, standardTuning)), x, y + 21, 10.5f,
                    on ? 0xFF33420F : GREY, false);
        }

        private void drawToneButton(Canvas cv) {
            float y = hu - 70f;
            RectF pill = new RectF(36 * d, y * d, 364 * d, (y + TunerUi.TONE_H) * d);
            p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(PANEL);
            cv.drawRoundRect(pill, 27 * d, 27 * d, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f * d); p.setColor(EDGE);
            cv.drawRoundRect(pill, 27 * d, 27 * d, p);
            if (!hasMic()) {
                text(cv, micPermanentlyDenied ? "Allow microphone in Settings" : "Allow microphone",
                        200, y + 35, 17, Color.WHITE, true);
                return;
            }
            Path play = new Path();
            play.moveTo(68 * d, (y + 17) * d);
            play.lineTo(68 * d, (y + 37) * d);
            play.lineTo(85 * d, (y + 27) * d);
            play.close();
            p.setStyle(Paint.Style.FILL); p.setColor(LIME);
            cv.drawPath(play, p);
            text(cv, "Play correct tone (stereo)", 212, y + 34, 15.5f, Color.WHITE, true);
        }

        // ----- touches -----
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() != MotionEvent.ACTION_UP) return true;
            float x = e.getX() / d, y = e.getY() / d;
            if (x < 118 && y < 66) {                       // Auto
                chromatic = false; selected = -1; resetReading();
                return true;
            }
            if (x > 330 && y < 66) { showSettings(); return true; }
            if (x < 128 && y >= 56 && y < 108) { showCapoPicker(); return true; }
            float hb = hu - 86f - 44f;
            for (int row = 0; row < 3; row++) {
                float by = TunerUi.rowY(TunerUi.HEAD_TOP, hb, row);
                if (Math.hypot(x - TunerUi.BUTTON_X, y - by) < 46) return pick(TunerUi.LEFT_BUTTONS[row]);
                if (Math.hypot(x - (TunerUi.DESIGN_W - TunerUi.BUTTON_X), y - by) < 46) return pick(TunerUi.RIGHT_BUTTONS[row]);
            }
            if (y > hu - 78f && x > 56 && x < 344) {       // tone / microphone
                if (!hasMic()) {
                    if (micPermanentlyDenied) {
                        // Android will not show the permission box again;
                        // the app's Settings page is the only way back.
                        try {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (RuntimeException ignored) {}
                    } else {
                        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                    }
                } else if (chromatic) {
                    if (shownMidi >= 0) playTone(TunerUi.midiHz(shownMidi));
                    else { message = "Pluck a string first"; invalidate(); }
                } else {
                    int i = activeString();
                    if (i >= 0) playTone(Tuning.freq(i, capo, standardTuning));
                    else { message = "Tap a string first"; invalidate(); }
                }
            }
            return true;
        }

        private boolean pick(int i) {
            chromatic = false;
            selected = i;
            resetReading();
            return true;
        }
    }
}
