# RVTuner

A guitar tuner that talks. Made by Roger Vixama.
Sponsored by Primeflex Services LLC (sponsor only — plain text, no link,
no ad network, no tracking).

Offline only — no accounts, no tracking, no internet permission. The only
permission is the microphone, and nothing is recorded or sent anywhere.
Free and open source under GPL-3.0 (see LICENSE and NOTICE), on its way
to F-Droid.

- Package: `com.roger.rvtuner`, version 2.7 (code 14), min Android 8 (SDK 26), target SDK 34
- v2.7 F-Droid release prep (Roger's decisions, Dec 23, 2026): new users
  start in standard A440; existing installs keep their tuning (saved
  choice wins, an upgrade with none keeps Roger's easier tuning — his
  own guitar is never silently retargeted; the resolved choice is
  written back once). Steel/nylon strings switch in settings, default
  steel (Roger's guitar); nylon listens softer/warmer for classical
  players (lower level bars, stricter brightness, faster-fade envelope,
  beating-tolerant proof) with voice/noise rejection unchanged in both.
  Settings About section: "Made by Roger Vixama", sponsor line as
  sponsor only. GPL-3.0 LICENSE + source headers; mascot/icon under the
  same license (NOTICE). Store metadata/changelog updated; nothing
  published or submitted. Tests: 261 passed, 0 failed (225 existing +
  36 new: default-resolution cases, all 9 chart chords on synthetic
  nylon in standard mode, quiet/capo/Joe-sequence nylon, nylon single
  strings believed, talking/TV/noise/silence/held-voice silent in nylon
  mode, steel/nylon switch mid-proof). Synthetic only; a real nylon
  guitar test is still outstanding (Roger plays steel).
- v2.1 chord detector: strum a full chord and a big banner pops up in
  writing ("You strummed / A minor") and the phone says the chord name out
  loud (text-to-speech). Settings gear has a "Talk: say the chord name"
  toggle, default ON; off = written name only. Detection is chroma +
  major/minor templates for all 12 roots, corrected +75 cents for Roger's
  lowered tuning so chords are named by the shape held. A single plucked
  string does not trigger it; listening pauses while the voice speaks so
  the phone cannot hear itself. All v2.0 tuner behaviour, tuning targets
  and settings unchanged. Synthetic test: all 9 chart chords (C, A, Am, D,
  Dm, E, Em, G, F barre) named correctly at his flat tuning; single string
  and silence return nothing. No on-device mic test yet.
- v2.2 voice false-trigger fix: on Roger's phone v2.1 named chords from his
  talking with the strings still (every frame was analysed, 3 frames in a
  row was enough, and a voice's harmonics spell root+fifth+third). Now a
  chord must prove itself like a string does in StringSoundFilter: a clear
  strum onset from relative quiet, then ~680 ms of the same chord name in
  >=3/4 of frames with a fading strum envelope and no second onset (next
  syllable restarts the proof). Frames also need all three chord tones as
  low fundamentals (65-500 Hz) and low high-frequency energy, with raised
  level/score bars. Peak frequencies are interpolated, which also fixed
  the F barre reading as F# at low frequencies. Talk toggle, banner,
  tuning targets and all other settings unchanged. Tests: 149 passed,
  0 failed (111 existing + 38 chord-gate: 9 chart chords loud/quiet,
  sequences, and talking/singing/TV/noise/silence/single-string all
  silent). Real-room test is Roger's.
- v2.3 capo mode (Roger's ask, Dec 22, 2026): a "Capo: Off/1/2/3/4"
  pill under Auto on the main screen (same big picker in the settings
  gear), default Off, remembered between opens (SharedPreferences).
  With a capo set, the chord detector subtracts that many semitones so
  it names the SHAPE held (Am shape capo 1 or 2 = "A minor"; Joe's
  Am-F-Dm-G at capo 2 announces Am, F, Dm, G), the banner shows
  "Capo N (shape)", single-string tuning targets shift up N semitones
  from his lowered targets (string buttons, readout and reference tone
  follow; the string filter's range shifts too, so a capo-4 high e at
  ~398 Hz is believed), and it no longer says "tune down" just because
  the capo is on. Capo Off is exactly v2.2; chromatic mode stays
  standard A440 with the capo ignored there; Talk toggle, voice
  rejection, banner, beep and all other settings unchanged. Tests:
  177 passed, 0 failed (149 existing + 28 capo: Am/C/G shapes at capo
  1-4, Joe sequence capo 2, capo-Off naming unchanged, talking/noise/
  silence/single capoed string still silent, capo tuning targets and
  auto-detect). Synthetic only; real-room test is Roger's.
- v2.4 mascot (Roger's approved anime picture of himself, black t-shirt,
  holding his little guitar, Dec 22, 2026): cut out from its blue
  background and bundled as one small WebP (36 KB, no video). He sits in
  the top-right corner under the settings gear, clear of Auto/capo, the
  note, meter and every button, gently bobbing/swaying like he is
  strumming along (~20 fps redraw, pauses by itself when the app is
  backgrounded, never touches the mic thread), and does a happy bounce
  synced with the banner/voice when a chord is named (banner text shifts
  left and long names step down a size so he never covers a letter).
  Settings gear "Show mascot" toggle, default ON, remembered. Capo,
  Talk, voice rejection, tuning targets and all other settings
  unchanged. Tests: 177 passed, 0 failed. On-device look is Roger's test.
- v2.5 bug-inspection fixes (Roger's ask, Dec 22, 2026): Talk, beep and
  chromatic settings are now remembered like capo/mascot (they reset on
  screen recreation before); settings and capo dialogs scroll so Close
  stays reachable on small screens/large fonts; microphone open/start
  failures cannot crash the app, stopping the mic stops the recorder
  before joining the thread (no zombie thread on the next session), and
  a permanently denied microphone sends Roger to the app's Settings page
  instead of a dead button; shared detector state (chord gate, string
  filter, smoothing) is synchronised across audio/UI threads; detection
  timing uses a monotonic clock so wall-clock changes cannot stall a
  proof; the voice guard waits until speech really finishes and missing
  TTS voice data stays silent (banner still shows); the mascot animates
  only while the screen is resumed; chromatic string buttons show
  standard A440 Hz. No feature, tuning target or default changed.
  Tests: 183 passed, 0 failed (177 existing + 6 targeted: capo changed/
  re-picked mid-proof, gate reset mid-proof, rapid capo toggles, long
  silence then chord, same chord twice). On-device test is Roger's.
- v2.6 standard-tuning mode + F-Droid prep (Dec 23, 2026): settings
  gear "Standard tuning (A440)" switch, remembered, default OFF.
  Off is Roger's easier tuning exactly as before; on, tuner targets,
  auto-detect, string buttons, reference tone and chord naming follow
  normal A440 (82.41 / 110.00 / 146.83 / 196.00 / 246.94 / 329.63 Hz,
  exact equal temperament, no 75-cent correction). Capo shape naming,
  Talk, mascot, beep, chromatic and voice/noise rejection unchanged in
  both modes; switching tuning mid-proof drops the chord proof.
  Readout and settings info name the active tuning. F-Droid prep:
  signing password removed from build-apk.sh (env RVTUNER_KS_PASS or
  local-only .keystore-pass; .gitignore covers keystore/password/build
  output), RVTUNER_UNSIGNED=1 builds the unsigned APK F-Droid signs
  itself, fastlane store metadata draft (title/short/full description,
  changelog, 512x512 mascot icon) in fastlane/, PRIVACY.md, and a draft
  fdroiddata recipe in fdroid/. Nothing published; license and public
  repo are Roger's decisions. Tests: 225 passed, 0 failed (183 existing
  + 42 standard-mode: exact A440 targets, strings/capo/chords at A440,
  Joe sequence capo 2, talking/TV/noise/silence/single-string silent,
  lowered mode unchanged). Synthetic only; real-room test is Roger's.
- Small blue "Sponsored by Primeflex Services LLC" text under the title
  (v1.5) — plain text only, no link, still offline.
- v2.0 screen, all original code and artwork drawn with Canvas (no other
  app's assets, icon, text or branding): dark tuner face, Auto toggle and
  settings gear at the top, note + octave (E2 A2 D3 G3 B3 E4) large in the
  middle, a broad semicircular meter (+/-50 cents, white ticks every 2
  cents, neighbouring semitones at the ends, Roger's red/green lights on
  the arc, long tapered needle — grey at rest, red far off, green centred),
  Hz and cents under the pivot, and an original wooden headstock below
  with the six circular string buttons flanking it where the real tuners
  sit (left D3 A2 E2, right G3 B3 E4, each with its Hz; selected larger in
  lime). "Play correct tone (stereo)" pill at the bottom. One portrait
  screen, no scrolling. Settings gear: Chromatic toggle (standard A440 —
  the string-only filter still applies, so talking is still ignored; note
  Roger's guitar sits about 75 cents under standard there) and the in-tune
  beep on/off. No ads, premium, rate or share anything. Desktop mock of
  the layout: test/preview.py.
- E A D G B e (78.91 / 105.33 / 140.59 / 187.68 / 236.45 / 315.63 Hz) —
  Roger's easier tuning (v1.5): steel strings felt too tight at standard
  (82.41 / 110.00 / 146.83 / 196.00 / 246.94 / 329.63 Hz), so the thin
  high e is 315.63 Hz and every other string is aligned to it by the same
  ratio (standard x 315.63/329.63, about 75 cents below standard — less
  than a half step), so all strings match each other. It will not match
  standard-tuning recordings/other instruments, and a capo raises pitch
  from wherever the guitar is tuned — tune first, then capo, then set
  the capo fret in the app (v2.3) so names and targets follow.
  (v1.2/v1.3 were aligned to a 300 Hz high e; v1.4 was standard.)
- Lights across the meter (v1.4): five red LEDs on the flat side, a big
  green light in the middle, five red on the sharp side. Reds fill in
  from the edge toward the middle as the string gets closer; the green
  middle light comes on only in tune (within 5 cents), with the beep.
- "Play the correct tone (stereo)" (v1.4): a rich guitar-like note in
  true stereo — fundamental strong and identical in the middle, harmonics
  panned differently in each ear, quiet room reflections at different
  fixed delays. No detuned chorus, vibrato or moving delay, so the heard
  pitch is exactly the target in both ears. Detection pauses while it plays.
- Strings only (v1.3): before the needle may move, a sound must have a
  string-shaped spectrum (energy on the harmonic series, much of it in the
  first three harmonics, little above 4 kHz, pitch in this guitar's range),
  hold its pitch within 30 cents with no gaps for at least 320 ms (speech
  slides and stops between syllables; vibrato swings), and fade gradually
  like a pluck (a held voice, hum or fan stays level, then stops suddenly).
  Once a string is believed the needle follows it normally, tuning peg and
  all, and a different pitch must prove itself as a new string before it can
  take over, so talking over a ringing string is ignored. Expect the needle
  about a third of a second after the pluck. Honest limits: this is strong
  filtering, not voice recognition — a straight sung note faded out slowly
  and steadily, or a piano/another guitar on TV at a similar pitch, can
  still get through, because acoustically they resemble a string. Pluck
  close to the phone, one string at a time.
- YIN pitch detection with noise gate and median smoothing; auto-detect or tap a string;
  needle turns green within 5 cents and the phone beeps once when a string has
  settled in tune for 350 ms (re-arms after clearly leaving the green, a new
  pluck, or a string change; detection pauses during the beep);
  reference tones at the easier-tuning targets (315.63 Hz for the high e)

## Install on the phone (Galaxy S23 FE)

1. Download `RVTuner-v2.6.apk` onto the phone and tap it (rename to add
   `.apk` first if the download loses the ending).
2. If Android asks, allow "Install unknown apps" for the app you downloaded it with
   (for example Chrome or My Files), then tap Install. If Play Protect warns about an
   unknown app, choose "Install anyway" — this app was made for you personally and is
   not on the Play Store.
3. Open RVTuner and tap Allow when it asks for the microphone.
4. Pluck one string close to the phone. Green middle light + a beep = in tune.

## Rebuild

`./build-apk.sh` — needs a JDK 17 and Android SDK platform 34 + build-tools 34.0.0
(default locations under `~/workspace/tools/`; ANDROID_SDK_ROOT/JAVA_HOME are
honoured). Signing password from `RVTUNER_KS_PASS` or a local-only
`.keystore-pass` file — never commit the password or `rvtuner.keystore`
(.gitignore covers both). Keep the keystore backed up: future personal
versions must be signed with the same key to install over the old app.
`RVTUNER_UNSIGNED=1 ./build-apk.sh unsigned.apk` builds unsigned, the way
F-Droid does (it builds from public source and signs with its own key).

Tests: compile `PitchDetector.java`, `Tuning.java`, `InTuneBeepGate.java`,
`StringSoundFilter.java`, `MeterLights.java`, and `ReferenceTone.java`, and `TunerUi.java`
with `test/PitchTest.java` and run `PitchTest` (261 checks at v2.7; the
original 111 were: all six easier-tuning strings as sines and with guitar harmonics,
detuned, quiet, noisy, silence, white noise, the easier targets (each checked as standard x 315.63/329.63, spacing unchanged), auto-detect boundaries, the beep gate rules, and whole synthetic
sounds fed through detector + string filter as the app does — strings
including weak fundamental, bright, long-sustaining, quiet, over room noise,
with talking behind them, detuned, tuning-peg glide and string changes, all
shown; talking at male/higher pitch and slowly, singing with vibrato and
held straight notes, TV dialogue over music, white/pink noise, fan, hum,
knocks and a steady whistle, all shown zero frames; meter lights — green only within 5 cents, reds
walking from the flat/sharp edge to the middle, exact symmetry; stereo
reference tones for all six strings — channels genuinely different
(correlation 0.65-0.83), balanced, no clipping, and each ear measured
within 0.1 cents of target; v2.0 screen logic — headstock button order, note labels, needle angle and clamping, arc lights, chromatic A440 notes, and layout clearances at Galaxy height). Synthetic only: no
on-device microphone test.
