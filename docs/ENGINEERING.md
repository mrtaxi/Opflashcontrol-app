# OnePlus Flash Control — engineering log

Public, sanitized engineering log for the `mrtaxi/Opflashcontrol-app` fork.
Local paths, test artifacts and the private working copy (`PROGRESS.md`,
gitignored) are removed. Keep this file updated after every milestone.

---

## Status

| Stage | Scope | State |
|---|---|---|
| 0 | Fork of Bartixxx32/Opflashcontrol-app, baseline v1.6.4 | done |
| 1 | Root cause and fix: preserve camera LED triggers on cleanup | PR #150 merged upstream (`e8ebe1b`), upstream v1.6.5 released |
| 2 | Fork debug CI workflow (`testDebugUnitTest assembleDebug`) | done, green |
| 3 | Material 3 Compose redesign, three tabs, one-handed layout | done, verified on device |
| 4 | System per-app language: English, Polish, Ukrainian | done, verified on device |
| 5 | LED brightness scale measured; root-range remap planned | measured; not implemented |
| 6 | Fork release preview `v1.6.4-modern-ui.1` with APK and README download link | done |

Active GUI branch: `feat/modern-ui` on the fork.
Bugfix branch: `fix/camera-led-trigger` (PR #150, kept separate from the GUI
branch so the upstream fix remains reviewable).

PR #150: <https://github.com/Bartixxx32/Opflashcontrol-app/pull/150>

Fork release preview:
<https://github.com/mrtaxi/Opflashcontrol-app/releases/tag/v1.6.4-modern-ui.1>
(tag `v1.6.4-modern-ui.1`, commit `11f87ae`, test-signed APK
`opflashcontrol-1.6.4-modern-ui.1.apk`, 37,787,323 bytes, SHA-256
`b431957838c84659e3be560f4e185cebd30bd2d525d1004d8e53f63a90924f28`).

---

## Target devices

| Device | Platform / ROM | Role |
|---|---|---|
| OnePlus Ace 2 Pro | Snapdragon 8 Gen 2 (kalama), ColorOS 14 / Android 14, rooted | Primary test device for the fork |
| OnePlus 7 Pro | Snapdragon 855, author's device, dual-LED layout | Upstream author; not directly accessible for fork testing |

The upstream app targets rooted OnePlus devices with dual-tone flash LEDs and
offers a CameraManager fallback on non-rooted Android 13+ devices.

---

## Stage 1 — camera LED trigger fix (PR #150)

### Root cause

Linux LED core `brightness_store()` calls `led_trigger_remove()` whenever a
brightness node is written with `0`. OnePlus camera HAL drives the
torch/flash/switch LEDs through registered triggers, for example:

- `led:torch_0` -> `torch0_trigger`, `led:torch_1` -> `torch1_trigger`;
- `led:flash_0` -> `flash0_trigger`, `led:flash_1` -> `flash1_trigger`;
- `led:switch_2` -> `switch2_trigger`.

The old cleanup/off path wrote `0`, permanently detaching these triggers until
reboot. As a result, the system Quick Settings flashlight and camera torch
stopped working after using the app. The symptom is not SoC-specific: the
upstream author reported the same intermittent behavior on a OnePlus 7 Pro in
issue #2, while the fork reproduced it reliably on a OnePlus Ace 2 Pro.

### Fix

In `LEDControlUtil.kt`:

- `powerOffCommands()` reads the currently attached trigger name from the
  LED's `trigger` sysfs file, writes `0`, then re-attaches that exact trigger.
- If the trigger was already detached, for example after upgrading from an
  older app version, it re-attaches the derived default trigger only when
  that trigger name is present in the available trigger list.
- All brightness writes are guarded with `[ ! -e path ] || echo ...`, and
  `powerOffCommands()` skips missing nodes via `if [ -e path ]`. This keeps
  cleanup working on dual-LED phones where optional `torch_2/3` nodes do not
  exist, even with `set -e` enabled.
- The root shell batch runs with `set -e`; non-zero exit status and shell
  output are propagated as failures instead of being silently ignored.
- `cleanup()` powers off every discovered torch/flash/switch brightness node
  and restores each trigger.

### Verification

- Updated `LedControllerTest` command assertions.
- Fork CI `Build debug APK` run `50939079345` green (unit tests + debug APK).
- On-device check on Ace 2 Pro: app On -> Off -> Home cleanup left all five
  triggers attached; Quick Settings flashlight worked on first tap.
- Root cause and recovery commands posted to upstream issue #148.
- PR #150 description updated for guarded optional LED nodes; Sourcery review
  items marked addressed.
- Upstream author replied on 2026-12-22: "Thanks, that was the actual root
  cause — I had no idea writing 0 to brightness detaches the triggers.
  Merging." PR #150 was merged by Bartixxx32 at 2026-12-22 13:17 UTC as merge
  commit `e8ebe1bf951316e533faf3ca42be9f1e6858a811`; issue #148 was closed.
- Upstream released **v1.6.5** on 2026-12-22 with the trigger fix, release
  flashlight control on exit, and root/path/non-root work. Upstream release:
  <https://github.com/Bartixxx32/Opflashcontrol-app/releases/tag/v1.6.5>.
  Fork branches already include the PR #150 fix (`dd3be2f`).

---

## Stage 2 — fork CI workflow

The upstream workflow depends on release secrets that are not available in the
fork. The fork uses a simple `Build debug APK` workflow:

```yaml
./gradlew testDebugUnitTest assembleDebug --stacktrace
```

It uploads `app/build/outputs/apk/debug/app-debug.apk` as artifact
`opflashcontrol-debug-apk` on pushes and manual dispatch. Each CI debug APK is
signed with a fresh debug certificate, so installing over a previous debug
build requires uninstall/reinstall.

---

## Stage 3 — Material 3 Compose redesign

### Decisions

- Dark theme only.
- Jetpack Compose + Material 3 using the existing Compose BOM; host Compose
  with `ComposeView` so no new activity-compose dependency is needed.
- Tabs are accepted: **Controls / Advanced / About**.
- Primary power button and master brightness slider belong in the thumb zone;
  top of the screen is informational.
- Dangerous/extreme features are separated from the normal flow.
- Existing LED/brightness/root/non-root behavior and PR #150 trigger
  restoration are preserved.

### Architecture

- `MainActivity` extends `AppCompatActivity`, owns LED/preferences/safety
  state as Compose-observable properties, and renders `MainScreen()`.
- `LedController` remains the single LED command layer; root batches stay
  serialized on its single executor.
- Preferences: `burn_aware`, `default_brightness` (existing) and `quad_led`
  (new, persisted in `OpFlashControlPrefs`).
- Compose state lives in the activity; there is no ViewModel dependency.
- Cycle jobs run on `Dispatchers.Default`; UI/state updates run on the main
  dispatcher. The root command queue is never flooded from the main thread.
- `onPause` stops safety/cycles/countdown/cooldown, runs `ledController.cleanup()`
  and resets on-state so the system can reclaim the flashlight.

### Tabs

**Controls**

- Status hero card: on/off state, current configured brightness, root or
  non-root mode.
- Master brightness card anchored near the bottom thumb zone using
  `BoxWithConstraints` + `heightIn(min = viewportHeight)` and
  `Arrangement.SpaceBetween`; expands upward when fine tuning opens.
- Root scale 0–500; non-root slider maps 1..`maxTorchLevel` through
  `levelToBrightness()` / controller mapping.
- Save-current-as-default action; `default_brightness` stored on the same
  0–500 scale used by the Quick Settings tile.
- Collapsible `Fine tuning`: White and Yellow sliders; White 2 and Yellow 2
  appear when Quad-LED mode is enabled.

**Advanced**

- Brightness safety limit card. Root only. Normal behavior preserved:
  brightness above 120 for more than 20 seconds is reverted to 80 (master,
  white, yellow and enabled quad channels), with a toast and latch until
  values are safe or burn-aware is enabled. Disabling the limit shows an
  explicit error-container warning and persists `burn_aware`.
- Quad-LED mode switch; when enabled while lit, re-applies current channels
  to `torch_2/3` paths.
- Light cycles:
  - white/yellow alternate (root only);
  - brightness cycle (root, or non-root when device exposes multiple torch
    levels);
  - delay slider 50–3000 ms, cycle brightness 1–500 (root);
  - leaving the tab or pausing stops active cycles and turns LEDs off.
- Eye Destroyer card (root only):
  - warning icon, high-risk subtitle and warning text;
  - Arm -> 3 second countdown with Cancel;
  - high-power flash LEDs for a short 300 ms pulse;
  - full `cleanup()` in `finally` so triggers are restored even if the
    coroutine is cancelled;
  - 5 second cooldown before arming again;
  - main LED turned off before the pulse; countdown cancelled on tab change.
- Non-root devices see only the root-required notice plus available cycle
  controls; root-only cards are hidden.

**About**

- App version from package manager, root availability and active LED mode.
- Language explanation pointing to the Android system per-app language
  setting; no in-app language selector.
- Supporters card opens the Compose supporters screen. The upstream
  "Buy me a coffee" donation UI was intentionally removed from the fork
  (GPL-3.0 allows modification; author attribution and supporters list are
  kept).
- `SupportersActivity` rewritten with Compose and Glide via `AndroidView`;
  root is a `Surface` so default content color is correct in the dark theme.

### Cleanup

Removed legacy `BaseActivity`, `MainActivity2`, `ExperimentalActivity`,
`SupportersAdapter` and all XML layout files; removed `viewBinding` from
Gradle. Features from the quad-LED and experimental screens are folded into
the Controls/Advanced tabs. Quick Settings `LEDControlTileService` remains.

---

## Stage 4 — localization

- `res/xml/locales_config.xml` declares `en-US`, `pl`, `uk`.
- `AndroidManifest.xml` sets `android:localeConfig="@xml/locales_config"`.
- Default `values/strings.xml` is English; `values-pl/` and `values-uk/` are
  complete translations.
- Language follows the Android system per-app language setting, matching the
  approach used in the maintainer's Wattmeter app.
- Verified on device by switching app locales with
  `cmd locale set-app-locales com.bartixxx.opflashcontrol --locales ...`:
  system default rendered Ukrainian, `en-US` rendered English, `pl` rendered
  Polish. Locale override was cleared afterwards.

---

## Stage 5 — LED brightness scale measurement (planned remap)

Measured on OnePlus Ace 2 Pro (2026-12-22) by writing values to
`led:torch_0/brightness` and `led:torch_1/brightness` with `led:switch_2`
enabled, then reading the brightness nodes back. The root app scale 0–500 is
not 500 smooth steps at the LED: the OPLUS driver remaps it to a 0–250
hardware range and clamps a minimum nonzero level.

| App/sysfs write | Driver readback | Meaning |
|---|---|---|
| 0 | 0 | off |
| 1 | 0 | off (below driver minimum) |
| 2–27 | 13 | clamped minimum (~5.2% of 250) |
| 28–29 | 14 | first steps |
| 30 | 15 | |
| 40 | 20 | |
| 80 | 40 | |
| 120 | 60 | |
| 200 | 100 | |
| 500 | 250 | maximum |

Both `led:torch_0` and `led:torch_1` were also swept individually; their
readback tables were identical, so the White and Yellow fine-tuning sliders
share the same driver mapping and minimum.

Empirically, for writes `>= 2` the driver readback is approximately
`max(13, floor(value / 2))`; write `1` becomes `0`. Consequences:

- Effective non-zero range is about **250 hardware levels** (`13…250`), not
  500; values `2…27` all produce the same minimum light.
- Minimum usable root GUI value is `2`; `1` leaves the LED dark while the UI
  may still show "on".
- The lower ~5.2% of brightness is unreachable in root mode.
- The upstream root slider (`0–500`) and the fork's current Compose root
  slider inherit this misleading scale.

Future remap (not implemented yet):

- Present a truthful root brightness scale: either `13…250` mapped directly
  to the driver range, or at minimum clamp the root UI slider to `2…500` and
  treat `0/1` as off. Never sanitize `0` to `1` for main torch brightness.
- If the UI scale changes, update all consumers consistently:
  `default_brightness` preference migration, safety limit `120` / safe `80`
  (currently expressed on the 0–500 request scale), Quad-LED/fine-tuning
  sliders, cycle brightness, Eye Destroyer values, Quick Settings tile
  `brightnessSteps`, and localized value labels.
- Non-root control is separate: it maps to CameraManager torch strength
  levels (`1..maxTorchLevel`), not to this 0–250 sysfs range.

### Needs testing: independent White / Yellow control

User report (2026-12-22): turning the two LEDs on separately appears not to
work in the current GUI. Treat this as unverified but suspected broken; test
on device before changing behavior.

Likely causes to check:

- `applyCurrentLedState()` and the On path treat fine-tuning value `0` as
  "unset" and substitute `masterBrightness`, so setting Yellow (or White) to
  `0` does not turn that channel off while the other is on.
- `LedController.sanitizeBrightness()` maps `0 -> 1`; the driver maps `1 -> 0`
  for torch nodes (see the measured mapping above), so sending `1` might
  actually allow one channel to stay dark, but the app never reaches that
  path because of the master fallback.
- Both torch channels are enabled through the shared `led:switch_2` node;
  verify whether channel `off` is per-LED brightness or whether the hardware
  requires another switch node (`switch_0`/`switch_1` have trigger `none`).

Test plan:

1. In the GUI, turn on with White set (e.g. 100) and Yellow set to 0; check
   whether only White lights.
2. Repeat with Yellow set and White 0.
3. Inspect `led:torch_0/brightness`, `led:torch_1/brightness` and
   `led:switch_2/brightness` after each attempt; verify triggers remain
   attached.
4. Test raw sysfs writes separately (`1` vs `0` on one torch node while the
   other is lit), restoring triggers if `0` is written, to separate app
   fallback logic from hardware capability.
5. Decide the UI semantics: `0` should mean off for fine-tuning sliders once
   the user has touched them, with master only as the initial/default value
   for untouched channels; update prefs/default behavior if needed.

Planned GUI improvement (user request, 2026-12-22; not implemented yet):

- Add separate **on/off buttons/toggles for each LED channel** (White,
  Yellow, plus White 2 / Yellow 2 when Quad-LED mode is enabled). Sliders
  alone make per-LED switching inconvenient.
- Toggling a channel off should turn off only that LED while the other stays
  lit, preserving its brightness value; toggling it back on should restore
  that saved value (or the master/default value if it was never set).
- Keep the master power button and master slider separate; define clear
  state semantics for per-channel toggles versus fine-tuning sliders and
  persist per-channel enabled state if it survives restarts.
- Only implement this after verifying on device that independent channel
  control actually works (see test plan above).

### Idea: minimal yellow LED light control / tile

User request (2026-12-22; not implemented yet): add a "title/tile" (exact UI
form to confirm: Quick Settings tile, preset or dedicated control) for
minimal yellow LED illumination. Useful in the dark when bright flashlight is
unwanted. It should use the minimum usable Yellow channel level (driver
minimum 13/250), depend on verified independent Yellow control, and define
whether the White channel is off and how the tile interacts with the main
power state. Record as a future feature.

### Needs testing: Light cycles controls

User report (2026-12-22): the **Light cycles** section in Advanced appears not
to work as expected. Reported UI state included:

- description: "Continuous LED effects. Active cycles stop when you leave this
  tab or the app."
- Delay: `229 ms`
- Cycle brightness slider/value
- "White / yellow alternate" -> "Start alternate"
- "Brightness cycle" -> "Start brightness cycle"

Observed behavior needs reproduction on device; do not assume the buttons are
broken or that the cycle logic is correct until checked.

Test plan:

1. Root device: open Advanced, set delay to a clearly visible value (e.g.
   500 ms) and Cycle brightness to e.g. 80, tap Start alternate. Verify the
   White/Yellow channels actually alternate, the "Running" indicator appears,
   and the button switches to Stop alternate.
2. Tap Stop alternate / leave the tab / background the app; verify the cycle
   stops, LEDs turn off, and all torch/flash/switch triggers stay attached.
3. Tap Start brightness cycle; verify brightness visibly ramps up/down, the
   Running indicator appears, Stop works, and leaving tab/pause stops it.
4. Test changing Delay and Cycle brightness while a cycle is running; verify
   both values are actually read by the running loop (`cycleDelayValue`,
   `alternateBrightnessValue`).
5. Inspect logcat and sysfs (`torch_0/1/brightness`, `switch_2`, triggers) while
   starting/stopping; check whether `activeCycle`, coroutine job, and root
   command batches are actually running.
6. Check non-root behavior if a non-root device is available; brightness cycle
   should only appear when `maxTorchLevel > 1`.
7. Fix and document whatever is wrong, then record device verification.

Not implemented yet.

---

## Verification summary

| Check | Result |
|---|---|
| PR #150 fork CI `50939079345` | green |
| GUI branch CI `50944863815` | green |
| Thumb-zone layout CI `50945730461` | green |
| Final GUI CI `50946475234` | green (unit tests + debug APK) |
| Device: On/Off, slider, fine tuning | passed on Ace 2 Pro |
| Device: Advanced cards, cycles layout, Eye Destroyer countdown/pulse/cooldown | passed |
| Device: triggers after Off and Eye Destroyer cleanup | all attached (`torch0/1`, `flash0/1`, `switch2`) |
| Device: About, Supporters, back navigation | passed |
| Device: en-US / pl / uk via per-app locale | passed |
| Flashlight left off after testing | yes |

Screenshots are kept as local test artifacts outside the repository. The
README was rewritten for the fork without the old upstream preview
screenshots; public metadata screenshots are still the upstream ones until
new English screenshots are added.

---

## Build and test

- Fork CI: GitHub Actions `Build debug APK` workflow with JDK 21.
- Command: `./gradlew testDebugUnitTest assembleDebug --stacktrace`.
- Artifact: `opflashcontrol-debug-apk` containing
  `app/build/outputs/apk/debug/app-debug.apk`.
- On-device local Gradle build is unavailable; use CI artifacts and install
  with `pm install` on a rooted test device.
- Because debug APKs from CI use a fresh debug certificate, uninstall the
  previous debug build before installing a new CI APK.

---

## Where things live

- `app/src/main/java/com/bartixxx/opflashcontrol/MainActivity.kt` — state,
  LED/safety/cycle logic and Compose screens.
- `app/src/main/java/com/bartixxx/opflashcontrol/SupportersActivity.kt` —
  Compose supporters list.
- `app/src/main/java/com/bartixxx/opflashcontrol/LEDControlUtil.kt` —
  `LedController` root command generation, trigger restoration and cleanup.
- `app/src/main/java/com/bartixxx/opflashcontrol/ui/theme/` — dark palette,
  Material 3 theme and typography.
- `app/src/main/res/values*/strings.xml` plus `res/xml/locales_config.xml` —
  English/Polish/Ukrainian resources and per-app locale declaration.
- `.github/workflows/android.yml` — fork debug build workflow.
- `docs/ENGINEERING.md` — this sanitized public log.
- `PROGRESS.md` — private local working log, gitignored, not committed.

---

## Publication

- Fork release `v1.6.4-modern-ui.1` is published on GitHub Releases and is the
  current `releases/latest` target:
  <https://github.com/mrtaxi/Opflashcontrol-app/releases/tag/v1.6.4-modern-ui.1>.
- README Download section points to the fork Releases section; upstream
  donation and author-only download badges were removed from the fork README.
- The release APK is test-signed; switching from official or older preview
  builds requires uninstall because the certificate differs.

## Backlog

- Add screenshots of the new fork GUI **in English** to README/public
  metadata: Controls, Advanced, About (and optionally Supporters). Replace
  old upstream GUI screenshots; capture from the current release build.
- Open a GUI PR from `feat/modern-ui` if the fork changes should be proposed
  upstream.
- PR #150 is merged upstream and released as v1.6.5; no follow-up needed on
  that PR. Optionally sync fork `master` with upstream v1.6.5 when convenient.
- Optional GUI polish: TalkBack content descriptions for sliders, large
  font-scale pass, non-root device smoke test on Android 13+.
- Root brightness range remap: the Ace 2 Pro driver effectively maps the
  current 0–500 request scale to 0–250 with a minimum of 13 (`1` turns the
  LED off, `2–27` all give the minimum). Plan: switch to a truthful 13–250
  scale (or clamp `2–500` with explicit off semantics), migrate
  `default_brightness`, safety threshold/safe values, tile steps, cycles and
  labels together. See Stage 5.
- Test and likely fix independent White / Yellow LED control: user reports
  turning LEDs on separately does not currently work. Suspect the
  `0 -> masterBrightness` fallback and `0 -> 1` sanitize path; run the test
  plan in Stage 5, then update UI semantics so one channel can be off while
  the other is lit.
- GUI: add separate on/off controls for each LED channel (White, Yellow, and
  Quad channels when enabled) so per-LED switching is convenient without
  relying on sliders alone. Depends on independent control verification.
- Investigate Light cycles controls in Advanced: user reports Start alternate
  and Start brightness cycle (with Delay around 229 ms and Cycle brightness)
  do not behave as expected. Run the test plan in Stage 5 and fix/verify.
- Add a minimal yellow LED light option/tile for dark environments where
  bright light is unwanted; clarify whether it should be a Quick Settings
  tile, preset or dedicated control. See Stage 5.
- Keep upstream `LEDControlTileService` behavior intact; no tile redesign was
  attempted.
- Revisit documentation links in README only if requested; keep the upstream
  README focused on the original project description.

---

## Decisions

- Keep PR #150 (`fix/camera-led-trigger`) separate from the GUI branch.
- Never write `0` to an LED brightness node without restoring its camera
  trigger; read the exact active trigger first.
- Guard optional LED nodes with existence checks so dual-LED devices and
  `set -e` are safe.
- Dark-only Material 3 Compose UI hosted through `ComposeView`.
- Power control and master brightness stay in the thumb zone; dangerous
  features live under Advanced with explicit warnings and timing safeguards.
- Eye Destroyer is a short timed pulse, not a persistent high-power state, and
  always ends in full cleanup with trigger restoration.
- App language is selected only through the Android per-app language setting;
  no in-app language picker.
- Local private notes (`PROGRESS.md`) stay ignored; sanitized engineering
  history is committed in `docs/ENGINEERING.md`.
- Fork-only UI direction: the redesigned GUI is not planned for an upstream
  PR; only functional fixes (such as PR #150) are intended for upstream.
  Accordingly, the fork removes the upstream "Buy me a coffee" donation UI
  while keeping license/attribution and the supporters list; if any change
  is ever proposed upstream, upstream donation UI must not be removed.
