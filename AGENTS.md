# Muyu 木鱼: project guidance

PICO OS 6 Full Space app (Stage **Mixed**, passthrough), Spatial SDK BOM 6.1.9, package `io.embodit.muyufish`, v0.1.0.
A 1:1 wooden fish on a tray, with a mallet: knock it, merit +1; follow the lamp for 32 beats and see how steady you
are. Design contract: spatial-app-factory `apps/muyu-fish/design-package.json` (gate B 2026-11-19). The user moved it
to Full Space on 2026-11-22 (「木鱼按古筝做」): one-press spatial-anchor placing, drag by the tray any time, a hand
model with contact feedback, a mallet on each controller and one on the tray for the hands, strikes judged by passing
through the surface. Everything else (pages, copy, beat judge, sound) follows the design package.

Skeleton taken from the factory's zither app v0.1.4 (Stage Mixed + one system window + anchor placing + drag + hand
skeleton + BackKeys), then de-shelled: new git history, its domain / audio / pages replaced.

## Build / run (kj-alienware)

```bash
export JAVA_HOME="/c/Users/Admin/.pico/primer-cli/jdk/jdk-21.0.12.1+1"; export PATH="$JAVA_HOME/bin:$PATH"
export JAVA_TOOL_OPTIONS="-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT"
./gradlew.bat --offline :app:testDebugUnitTest assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> shell monkey -p io.embodit.muyufish -c android.intent.category.LAUNCHER 1
```
Unit tests also render `app/build/loudness/loudness-0.1.0.wav` (30 s of the middle zone at 120 bpm, default volume,
from the shipped clips). Sounds: `tools/make_sounds.py <mokugyo.mp3> <temple-blocks.mp3> app/src/main/res/raw`;
strings: `python tools/strings.py app/src/main/res` (edit the table there, never the XML); icon PNG:
`python tools/build_icon.py out.png`.

Launch **before** sending debug broadcasts. Screenshots: `tools/harness/emu.sh shot NAME` (emulator console, 2560 px).

## Frame

Fish frame (domain/Fish.kt): origin = the tray's top centre, +X to the user's right, +Y up, +Z toward the user (the
fish's slot side). Right-handed: `FishPose` is origin + yaw, no flips. The fish body is fitted by an ellipsoid measured
from the GLB (centre 0.25 W above its base, radial 0.505 W, vertical 0.35 W; W = 0.15 m × timbre scale).

## Code

| Path | What |
|---|---|
| `domain/Fish.kt` | `Timbre` (12 / 15 / 19 cm), `Zone`, `FishGeo` (tray, cushion, body ellipsoid, zones, strike points, mallet poses, lamp, tag), `FishPose`, `Placing` (one press, restore rule) |
| `domain/Strike.kt` | `StrikeDetector` (sphere passes into the surface, armed after 2 samples ≥ 8 mm clear, ≥ 0.15 m/s inward, per-hand 80 ms debounce, speed → strength), `MalletRig` (controller / hand mallets), `HeldMallet` (pinch to take, pinch at the pillow to put back), `Contact`, `Bounce`, `StandInHand` |
| `domain/Beat.kt` | `BeatJudge` (design beatMode.judge, one pass, median offset ±250 ms), `BeatInject` (debug grammar), `Tally` (today / total / 10-combo) |
| `domain/Drag.kt` | `GrabDrag` (start + displacement × gain, hand lost = frozen), `GrabZone` (the tray), `MoveGate` (0.3 s hold) |
| `domain/Targets.kt` | tap targets by entity name (`zone:left|center|right`, `mallet`, `beat_lamp`, `tag`, `tray`), `targetOf` |
| `platform/MuAudio.kt` | SoundPool, 16 voices, oldest fades 80 ms, 60 ms no-stack, ±2 % pitch, side 0.7, released in the background |
| `platform/input/BoardInput.kt` | factory template (D50): taps + short drags → taps, hover, files/input-log.txt |
| `platform/input/*` | hands (26 joints), controllers (rays, trigger, stick); the system draws the rays |
| `platform/Store.kt` | prefs, counts, best per tempo, last result, placement + anchor id |
| `ui/MuController.kt` | the one state machine (S00–S08, SP placing, SM moving), strikes, beat runs, the lamp |
| `ui/scene/MuScene.kt` | entities, per-frame strikes, mallets, placing / dragging, lamp, floating text, `MU/PLACE` 1 / 3 / 5 s |
| `ui/window/MuWindow.kt` | the control window (560 × 680 dp): placing card, 敲 / 跟拍 / 设置, welcome, how-to |

Assets: `assets/models/muyu_fish.glb` (Tripo candidate A, 9,618 triangles, calibrated at run time to 0.15 m wide);
tray, cushion, mallet, pillow, lamp and tag are procedural (design `assets[1]`).

## Debug broadcast (debug builds) and the QA shot list

`adb shell am broadcast -a io.embodit.muyufish.DEBUG -p io.embodit.muyufish --es cmd "<words>"`

| Command | Does (same entry as a real input) |
|---|---|
| `goto S01…S08` | S04 = `beat hold c1` + `beat inject <last tempo> 0x32`; S05 = `beat hold 11` + same; S06 = `beat inject 60 0x24 missx8` |
| `strike center|left|right|lamp` | a tap on that target (MuScene.tap) |
| `swing <zone> [pad|hand]` | a stand-in controller / hand swings down through the zone (real detector path) |
| `rest <zone> [ms]` | a stand-in fingertip rests on the surface with ±2 mm jitter (must stay silent) |
| `mallet up` | tap on the resting mallet (T3) |
| `timbre small|mid|large`, `text 0…5`, `mute on|off`, `vol low|mid|high`, `lang zh|en|system`, `reduced on|off` | the window's own events |
| `beat inject <bpm> <list>` / `beat hold <k|cN>` / `beat resume` / `beat cancel` / `beat start <bpm>` | design beatMode.injectGrammar (virtual clock, same judge) |
| `combo 9`, `count <today> <total>`, `newday`, `best <bpm> <score>` | counters |
| `reset ask|cancel` | the 今天清零 confirm (S02 + RESET_CONFIRM; also build/newgame-confirm.png) |
| `closepanel`, `reopen` | close the window / tap the 面板 tag |
| `place <x> <z> [yaw]`, `placehere`, `turn <deg>`, `replace`, `move <dx> <dz>`, `stick <v> <ms>` | placing and dragging (same paths) |
| `howto on|off`, `quit ask|no|yes`, `tab tap|follow|settings` | pages |
| `freeze float|strike|touch|off` | keeps a short-lived thing on screen for a shot |
| `replay <file>` | input-log TAP lines back through MuScene.tap |
| `fit`, `fitreset`, `dump` | overflow summary, state dump |

Shots (design states × LANG): S01 (`goto S01`), S02 × three fish × mallet rest / up, S02 + `strike center` 0.2 s,
S02 + BIG (`combo 9` → `strike center`), S02 + `reset ask`, S02 + `mute on`, S02 + W0 (`closepanel`), S03 (with and
without `best`), S04, S05 (recipes in the design), S06 four tiers + new best, S07, S07 how-to, S08, placing (`replace`).
