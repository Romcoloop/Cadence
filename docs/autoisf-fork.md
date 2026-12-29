# AutoISF fork: blended BG, the tuning card and easy tuning

Cadence, a build of AndroidAPS (github.com/Romcoloop/Cadence), changes the **OpenAPS AutoISF** plugin in
eight places. Everything else is upstream AndroidAPS.

**New install?** Auto ISF does not run until you take the three steps in
[First start](#first-start).

| What | Where in the app | Off means |
|---|---|---|
| 1. Blended BG for bg_ISF | AutoISF settings → Blended BG ISF weight | weight 0.0 = as upstream |
| 2. AutoISF log analysis (the tuning card) | card on the AutoISF plugin screen | reads only; writes on "Apply" |
| 3. Steps and activity | AutoISF settings → Steps and activity | all 5 switches off = as upstream |
| 4. SMB always with any sensor | AutoISF settings → SMB always with any sensor | switch off = as upstream |
| 5. Easy tuning: two sliders instead of the 15 numbers | AutoISF plugin settings → Easy tuning | switch off = the full settings are used |
| 6. Meal dose: the "Eating" button with a dose for each main meal (new, branch `meal-dose`) | AutoISF settings → Meal dose, and a card on the AutoISF plugin screen | switch off = as upstream |
| 7. Basal check: hours with basal alone show whether the basal of the profile fits (new, branch `basal-check`) | AutoISF settings → Basal check, and a card on the AutoISF plugin screen | switch off = no card; it only reads |
| 8. Learning: from the last weeks, how strong SMBs should be in a rise and when a quiet time needs less basal (new, branch `learning`) | AutoISF settings → Learning, and a card on the AutoISF plugin screen | both switches off = as before |

All of it is in the branch `main`. **Install builds from `main`.**
Build: GitHub Actions workflow "AutoISF APK" (phone and wear APK; `runTests = true` runs the APS unit
tests first).

> **Before you install a new APK:** Maintenance → Export settings.
> Nothing here changes a setting or the profile on its own. Every value is set by you: in the
> settings, or with the "Apply" button of the analysis card after a confirmation dialog.
> One part changes **dosing** by itself once you switch it on: Learning (chapter 11). It works
> inside fixed limits and is off by default.
> This is insulin dosing. Change one value at a time, in small steps, and talk to your diabetes team.

**Credits.** The AutoISF algorithm is ga-zelle's, as in upstream AAPS. The step rules of chapter 6
are ported from **OpenAPS AIMI** by MTR93600 (https://github.com/MTR93600/OpenApsAIMI,
`DetermineBasalAIMI2.kt`), with AIMI's thresholds. The blended BG idea (chapter 1) comes from
**Boost**. Everything, this fork included, is AGPL-3.0.

## First start

After the install Auto ISF is **not** running, and nothing on the screen says so. Three steps on the
phone come first. Until step 1 is done, Auto ISF is not even in the list of algorithms: the loop runs
on another one (OpenAPS SMB is the default), and of this manual only chapter 7 works.

**Auto ISF is your own choice and your own risk.** The app itself calls it an "experimental algorithm
for advanced users". AAPS lets you switch it on only in a development version, and only with
*engineering mode*. The AAPS documentation warns that engineering mode can break the loop entirely
([Development branch](https://wiki.aaps.app/en/latest/AdvancedOptions/DevBranch.html)). Cadence asks
for engineering mode only, because it also follows the release versions of AAPS. It keeps that
barrier and does not take the step for you. Engineering mode also opens other things that AAPS keeps
for developers, such as Autotune and a few hidden settings. Leave them alone if you do not know them.

1. **Engineering mode.** Put a file with the name `engineering_mode` into the folder `extra` of the
   AAPS directory on the phone. Only the name counts: the file can be empty, and the name must not
   end with `.txt` or anything else. The easy way is to copy any small file there and to rename it.
   Then close the app with **Exit** in the side menu and start it again: the app looks into the
   folder only once after its start.

   If you do not see a folder `extra`: **Maintenance → AAPS directory** shows the chosen folder, and
   a tap lets you choose one. Then make the folder `extra` in it yourself.
2. **Choose Auto ISF.** Side menu → **Configuration** → **APS** → **Auto ISF**. If it is not in the
   list, step 1 did not work: check the name of the file and the folder, then **Exit** and start the
   app again.
3. **Simple mode off.** **Settings** (the gear icon) → **General** → **Simple mode**. It is on
   after a new install, and the gear icon is crossed out while it is on. In Simple mode the settings
   of Cadence are hidden and use their defaults: you can not switch anything on.

After these steps Auto ISF runs with its default values. Its weights stay off until you switch on
**Enable AutoISF** in the *AutoISF settings*, or easy tuning (chapter 8). Cadence changes nothing in
the dosing until you switch one of its parts on.

## 1. Blended BG

`bg_ISF` normally looks at the current BG only, so it reacts late when BG rises fast. With a weight
above 0 the BG used for `bg_ISF` is moved up by a part of the rise the parabola expects in the next
20 minutes: `BG + weight × (predicted BG − BG)`. The idea comes from Boost.

Rules in code (`BlendedBg.kt`):

- only when the parabola fit is good (correlation ≥ 0.9, the same limit acce_ISF uses),
- only at or above target, and only when BG rises; falling BG always uses the real BG,
- the lift is capped at 36 mg/dl (2 mmol/l), the weight at 0.5,
- it changes `bg_ISF` only; `acce_ISF`, `pp_ISF` and `dura_ISF` are not touched,
- the final ISF is still limited by `autoISF_min` / `autoISF_max`.

The log shows it as `bgBlend` lines. A weight of 0.1–0.2 is a careful start.

There is one set of AutoISF and SMB delivery values, and the loop uses it all day. Earlier builds
had meal slots (own values for breakfast, lunch, dinner, the weekend and the night, chosen by the
clock). They were removed: the values stored in the slots are not used any more.

## 2. The tuning card: AutoISF log analysis

The card on the AutoISF plugin screen reads the log files on the phone (`AndroidAPS.log` and the
zipped older ones) and shows what AutoISF did in **the last hours**, whatever happened in them. It
never changes a value by itself. The card starts closed, as one row: tap its title to open it.

### 2.1 Controls

- **Hours:** a slider from 1 to 24 hours, and two quick buttons **3 h** and **6 h**. You do not type
  anything. The label shows the chosen hours. Changing it clears the result on screen. A quick
  button also starts the analysis.
- **Analyze** runs it for the hours of the slider.
- What to change comes first in the result. The facts of the hours, the values in use and the SMBs
  before a low are under **Details**.
- With easy tuning on (chapter 8) a suggestion is one step of a slider, and **Apply** moves the
  slider.
- The time looked at is the chosen hours before now. There are no meal times and no search for a
  meal: simply the last hours, with everything in them.
- **Apply** writes to the AutoISF settings.
- If the settings stored now are not the ones the last loop run used (a setting was changed after
  that run, or the run is from an older build that used a meal slot), there is **no suggestion**:
  it would start from the wrong number. Run the analysis again after the next loop run.
- The result stays on screen until you change the hours or press Analyze again.

### 2.2 What it shows

The title says the hours looked at (*Last 6 h*) and from when to when.

**Facts:** the peak (BG, time, how far above target), minutes above target +2 and +4 mmol/l, minutes
below 3.9, BG above target at the end, SMB count and units, how often `autoISF_max` cut the factor,
how often the SMB was as big as maxBolus allowed, the factor that drove ISF most.

**Values in use now:** all 15 AutoISF and SMB delivery numbers the loop uses now. Where the rules
suggest a change, the line shows it: `1.60 → 1.50`.

**Events:** every SMB in these hours that was followed by a low (below 3.9) within 3 hours, or by a
predicted low that stopped SMBs (`minGuardBG`), with the factor that drove that SMB.

If there are less than 6 loop runs in the chosen hours, the card says so. If the log does not cover
all of the time (the loop stopped, the log began late) or a temp target was active, the facts are
shown with a note, but there is **no suggestion**.

### 2.3 How a suggestion is made

Rules, no model, and they see only the chosen hours. Nothing is suggested from less than 2 hours of
runs with the same settings, and a change of a setting inside that time starts a new period. Each
suggestion has its own **Apply** button. They come from the same few events, so apply **one at a
time** and watch.

*Too much insulin* – when there were at least 2 lows after SMBs, or more than 4 % of the time below
3.9, or enough predicted lows: look at the SMBs before the lows. If at least half of them …

| … were | suggestion |
|---|---|
| cut by `autoISF_max` | `autoISF_max` − 0.1 |
| driven by acce_ISF | `bgAccel_ISF_weight` × 0.8 |
| driven by bg_ISF | `higher_ISFrange_weight` × 0.8 |
| at the maximum SMB delivery ratio | `smb_delivery_ratio_max` − 0.1 |
| as big as maxBolus allowed | `smb_max_range_extension` − 1 |

*Too little insulin* – only when there was no low and no event at all, more than 25 % of the time
above 10 mmol/l, and at least 24 runs high with the prediction still above target:

| … | suggestion |
|---|---|
| `autoISF_max` cut the factor in ≥ 30 % of those runs | `autoISF_max` + 0.1 |
| else bg_ISF drove them in ≥ 30 % | `higher_ISFrange_weight` × 1.1 |

Every suggestion names the number of events behind it, the value before and after, and one reason.
**Apply** asks first (the dialog says that the suggestion comes from a few hours only), writes the
value, and refuses if the value changed meanwhile. Values are clamped to the limits of the setting.

### 2.4 How to tune with it

1. A few hours are a sample of one. A meal can go wrong because of the carbs, a walk, a late bolus or
   a sensor. Do not change a value because of one bad time. Look at the same part of the day on the
   next days and change something only when the same thing repeats.
2. Choose the hours so that they fit what you look at: for a lunch at 12:00 look at 3 hours at about
   15:00. The values are the same all day, so a change made because of lunch also acts at breakfast,
   at dinner and in the night.
3. Apply one suggestion, then watch the next days.
4. Lows always win over highs: when there are lows, give less insulin first, even when there are
   also highs.
5. There are no statistics over many days, no whole-day view and no history of the changes. Write
   down what you changed (the log also has a line for each Apply).

## 3. Starting values

The table shows the values of the author's own setup, read from his log of 2026-10-27 (14:09),
next to the AutoISF defaults. They are **one person's values**, not a recommendation for anyone else.

| Setting | Author | AutoISF default | Note |
|---|---|---|---|
| autoISF_max | 1.6 | 1.0 (off) | 1.6 is already strong: ISF can be made 60 % stronger. |
| autoISF_min | 0.6 | 1.0 (off) | ISF can be weakened to 60 % when BG falls. |
| bgAccel_ISF_weight | 0.3 | 0.0 | Reacts to a fast rise. On 2026-10-27 acce_ISF hit the 1.6 cap. |
| bgBrake_ISF_weight | 0.08 | 0.0 | Brake on a fast fall. |
| pp_ISF_weight | 0.09 | 0.0 | Post-prandial rise. |
| lower_ISFrange_weight | 0.3 | 0.0 | Below target: weaker ISF. |
| higher_ISFrange_weight | 0.6 | 0.0 | Above target: stronger ISF. |
| dura_ISF_weight | 0.03 | 0.0 | Long plateaus above target. |
| Blended BG ISF weight | set by hand | 0.0 | Fork only (chapter 1). 0.1–0.2 is a careful start. |
| iob_threshold_percent | 90 % | 100 % | Above this share of max IOB no SMB. |
| smb_delivery_ratio | 0.5 | 0.5 | |
| smb_delivery_ratio_min | 0.6 | 0.5 | |
| smb_delivery_ratio_max | 0.8 | 0.5 | 0.8 = up to 80 % of the insulin needed in one SMB. |
| smb_delivery_ratio_bg_range | 0.25 | 0.0 | In mmol/l when below 10. |
| smb_max_range_extension | 5.0 | 1.0 | With an even target this allows an SMB of 5 × 30 min of basal (about 1 U at 0.39 U/h). This is what made the 0.95 U SMB on 2026-10-27. |
| SMB on even target | on | off | Together with the line above. |

Also from that log, for context: max IOB 6 U, max basal 1.9 U/h (≈ 5 × basal 0.39), autosens max 1.6,
maxSMBBasalMinutes 30, UAM 30, target 6.2 mmol/l, ISF 2.27 mmol/l/U, CR 12 g/U.

## 4. What is planned

1. Night metrics in the analysis: lowest BG, the course 23:00 → 03:00 → morning, and a clear line
   between "the basal in the profile is wrong" and "an AutoISF value should change".
2. Meal dose (chapter 9): after its suggestions have proven right for some weeks, an own switch
   that lets the app apply them by itself, with hard limits in code.
3. Meal dose: the "Eating" button on the main screen and on the watch.
4. Basal check (chapter 10): after its numbers have proven right for some nights, an "Apply"
   button that writes the hours you pick into the profile.
5. Optional "Explain with Claude": the app sends only the summary and the suggestion, never raw logs,
   and the model never decides a dose.
6. Later ideas: steps and heart rate from the watch as an activity signal (log first, act later),
   a manual stress / sick-day mode with its own 15 values.

## 5. For developers

- `plugins/aps/.../openAPSAutoISF/BlendedBg.kt` – chapter 1.
- The keys of the removed meal slots (`autoISF_slot_*`, `autoISF_meal_window_*`, `autoISF_slots_enabled`,
  `autoISF_weekend_slots_enabled`, `autoISF_holiday_*`) are gone from the code. Values an older build
  stored under them stay in the preferences of the phone and are not read.
- `logAnalysis/AutoIsfLogParser.kt` – one run per `Result: RT(...)` line, settings from the
  `OapsProfileAutoIsf(...)` line. `AutoIsfLogAnalyzer.kt` – statistics, events and the rule table of
  2.3. `AutoIsfRecentAnalyzer.kt` – the numbers of the last hours. `AutoIsfLogAnalysis.kt` – the analysis and
  "Apply".
- The unit tests of the APS module run in the "AutoISF APK" workflow with `runTests = true`. The
  preference schema snapshot (`app/src/testFull/resources/prefs-schema.txt`) is kept by hand and
  sorted.

## 6. Steps and activity

Five switches in AutoISF settings → **Steps and activity**. All are off; off = as upstream. The rules
are ported from OpenAPS AIMI (MTR93600/OpenApsAIMI, AGPL-3.0) and **only reduce**: they never add an
SMB or basal. Without step data nothing fires.

| Switch | What it does |
|---|---|
| Use the phone as step source | Picks **one** source for all step rules, never a mix. **On:** only the phone's step sensor. The phone also stores its steps in the database the way a watch does (5/10/15/30/60/180 minute rows, once a minute), so the upstream automation trigger "Steps count" works without a watch. Needs the **Physical activity** permission; the app asks for it in the permissions sheet. **Off:** only the steps sent by your watch. If the chosen source has no fresh data (under 15 minutes old), the step rules do nothing; there is no silent switch to the other source. An older watch app sends its 10 and 15 minute values as single 5 minute blocks and the app adds the blocks up; a watch app from AAPS #5499 on sends sums and the app takes them as they are. The app sees which form the watch sends, so both sources read the same way, also when the phone and the watch do not have the same version. A watch counts finished 5 minute blocks, so its newest value can be up to 5 minutes old. |
| Sport guard | Three levels from the steps (mild, guard, long). While you move: temp basal **0 %**, SMB 0 (mild: SMB × 0.8). After you stop: a short hold, then SMB and temp basal come back to 100 % slowly (30 to 120 minutes). The step limits of the levels are five settings under the switch (see 6.1). |
| Longer SMB interval after activity | After > 1500 steps in 3 h with BG < 120 mg/dl (6.7) at least 10 min between SMBs; while still moving (> 100/5 min and > 500/30 min, last SMB older than 20 min) at least 15 min. |
| Morning: SMB only after waking | Between the start and end hour (default 03:00–10:00) **no SMB until N steps are counted within one hour** (default 150, a setting). While asleep a dawn rise is corrected by temp basal only (as with SMB off). Waking is a latch: once open, the gate stays open until the end hour, also while sitting still at breakfast. Outside the window the latch is reset. Without step data nothing is blocked. Steps do not tell dawn from a meal; they tell sleep from being awake. Once awake, the rise shape (acce_ISF) and a declared meal decide. |
| Effort protection | From 25 steps/min the SMB gets smaller, at a brisk walk (40/min and more) down to ×0.45. After the walk the protection fades over 30 min (a short walk) up to 120 min (30+ min of walking). A short burst (5 minute window only) reduces the SMB now but does not start the long protection; that needs the 15 minute window. |

The loop log has a line `steps: steps (watch) 5m=… 10m=… 30m=… 60m=… 180m=…; …` (`phone` when the phone is the source; all windows are sums) and the reason carries
`afterglow …` and `sport guard: …` (see 6.1), `effort x0.62: SMB 0.80 -> 0.40U` or `Waiting …`.

A safe start: first only the step source (the switch **Use the phone as step source**), look at the step graph and the `steps:` log
line for a day or two. Then **Effort protection** (the mildest, gradual), then **Sport guard**. The
upstream automation with the trigger "Steps count" + the action "Start temp target" replaces AIMI's
"target 130 while active" rule, so that rule is not here.

For developers: `openAPSAutoISF/steps/` – `StepBuckets.kt` (minute buckets, window sums),
`PhoneStepCounter.kt` (interface; `AndroidPhoneStepCounter` in androidMain, iOS and desktop answer
"not available"), `AutoIsfSteps.kt` (store to the database, read, memory), `StepsActivityRules.kt`,
`EffortActivityBelief.kt` and `WakeGate.kt` (pure rules, tests in `commonTest`). `determine_basal` takes
`steps_activity: StepsActivity`. Keys `autoISF_steps_*` in `BooleanKey` and `IntKey`. `AutoIsfSteps.windows` picks the source (`StepSource`) and reads the watch rows as sums: `watchSendsSums` tells the two watch forms apart, `StepWindows.fromWatchBlocks` adds up the blocks of an older watch app and `StepWindows.fromWatchSums` takes the sums of a newer one. The sport guard is `ActivityAfterglow.kt`
(pure, with its memory kept in `AutoIsfSteps`); the temp basal limit runs after the dosing in
`DetermineBasalAutoISF.limitBasalBySteps`.

### 6.1 Sport guard in detail

The old guard let go at once when there were 0 steps in 5 minutes, and the dosing jumped back to
100 %. Now it has three levels and a slow way back.

The step limits are settings under **Sport guard** (the numbers below are the defaults). Each one has
a range, so a typing mistake cannot switch the guard off. A higher limit starts the guard later, so
there is less protection. The levels are checked from the highest down; a limit set below a lower
level only makes that lower level skipped. The fast start (400 in 5 min and 800 in 10 min) and the
"moving now" test (100 steps in 5 min, 25 steps/min over 15 min) are fixed.

| Setting | Default | Range |
|---|---|---|
| Mild: steps in 60 min | 2500 | 1000 – 5000 |
| Strong: steps in 30 min | 2000 | 500 – 4000 |
| Strong: steps in 60 min | 4000 | 1000 – 8000 |
| Long: steps in 60 min | 6000 | 2000 – 12000 |
| Long: steps in 180 min | 7000 | 2000 – 20000 |

| Level | Starts with (step sums) | While you move | After you stop |
|---|---|---|---|
| Mild | ≥ 2500 steps in 60 min | basal 0 %, SMB × 0.8 | no hold; SMB and basal go from 80 % to 100 % in 30 min |
| Guard | ≥ 2000 in 30 min, ≥ 4000 in 60 min, or ≥ 400 in 5 min **and** ≥ 800 in 10 min | basal 0 %, SMB 0 | 10 min hold (basal 0 %, SMB 0), then 50 % to 100 % in 60 min |
| Long | ≥ 6000 in 60 min or ≥ 7000 in 180 min | basal 0 %, SMB 0 | 10 min hold, then 50 % to 100 % in 120 min |

"Basal 0 %" is a zero temp basal. In the way back, "basal 50 %" means the temp basal may not be above
50 % of the profile basal. A lower temp stays as it is. The limit only makes the basal smaller.

Example, a 40 minute walk (guard level), 12:00 is the last step:
12:00–12:10 hold, no basal, no SMB · 12:10 SMB and basal at 50 % · 12:40 at 75 % · 13:10 back at 100 %.

Good to know:
- **How the level is chosen:** the level is taken at the time of the movement and kept in a memory.
  After the walk the 60 and 180 minute sums stay high for hours, so they are not used for the way
  back. A new level during the same way back can only be higher.
- **Moving or not:** "moving now" needs at least 100 steps in the last 5 minutes **and** a real pace of
  25 steps/min over 15 minutes. This is the same for a new start and for a walk that goes on or starts
  again during the way back. A new start also needs a level from the sums. A few steps at home (the
  kitchen, the toilet) never start the hold, also when the 60 and 180 minute sums are still high from
  a walk long ago.
- **High and rising glucose:** above 10 mmol/l (180 mg/dl) and rising, the way back is half as long,
  so a meal is not blocked for an hour.
- **Low or falling glucose:** under 4.5 mmol/l (81 mg/dl) or a fall of 5 mg/dl in 5 minutes or more,
  the SMB stays 0 during the way back. The basal still follows the ramp.
- **With Effort protection:** the stricter SMB factor of the two counts. They are not multiplied.
- **Bad glucose data:** if the run gives up (old data, noise, flat line), the guard does not set a zero
  temp. The loop never suspends on bad data.
- **Memory:** it is kept in the app only. After a restart of the app there is no way back, the
  guard starts again with the next walk.
- **No step data:** the guard does nothing and the dosing is at 100 %, also in the middle of a walk
  when the phone sensor stops. The memory is kept for the time of the gap.
- **No escape for high glucose while you move:** during the movement and the hold, the temp basal stays
  at 0 % and the SMB at 0 even when glucose is high. The "high and rising" rule works only in the way
  back. Watch it on a long walk or a run with a high start.
- The numbers are in the code (`ActivityAfterglow.kt`), not in the settings. Tell me if one of them is
  too strong or too weak after a few days of the log.

In the log (loop reason):
`afterglow GUARD: moving, basal 0%, SMB 0` · `afterglow GUARD: hold 4/10m, basal 0%, SMB 0` ·
`afterglow GUARD: taper 20/60m, x0.67` (+ `high and rising, half length` or `low or falling, SMB 0`) ·
`sport guard: temp basal 1.2 -> 0U/hr` (the basal limit changed the temp) · `sport guard: no SMB`.

## 7. SMB always with any sensor

AAPS lets **Enable SMB always** and **Enable SMB after carbs** work only with a glucose sensor that
filters its values itself (Dexcom G6 and G7, Libre 2, Libre 3, Syai Tag). With any other sensor these two
are off and hidden, and an SMB is given only with carbs on board or with a low temp target.

The switch **SMB always with any sensor** takes this limit off. It is in the AutoISF settings, in the section
**SMB and sensitivity** (and in the OpenAPS SMB settings), above "Enable SMB always", and it is **off by default**. This is not a change of
AutoISF, it changes a safety rule of AAPS.

- **It works at once:** "Enable SMB always" and "Enable SMB after carbs" are on by default, and with a
  sensor that is not on the list they were hidden until now. So SMB always is active from the moment you
  turn the switch on. Look at the two settings right after, and turn off the one you do not want.
- **Risk:** a sensor without filtering can show a jump that is not real. An SMB given for it can not be
  taken back, as a temp basal can. That can end in a low.
- **Before you turn it on:** know your sensor well, and use glucose smoothing (exponential or average
  smoothing in the configuration).
- **In the loop:** while the switch is on and the sensor is not on the list, the constraints of every run
  say `Safety: SMB always and after carbs allowed by the user though the active BG source has no advanced
  filtering`.
- **Simple mode** uses the default, so the limit stays on there.

## 8. Easy tuning

AutoISF has 15 numbers. Easy tuning replaces them with **two sliders**, for people who do not want
to learn all of them. It is off by default, and off means exactly as before.

**Where:** settings of the OpenAPS AutoISF plugin, at the top: the switch **Easy tuning**, and under
it the sliders **Rise** and **Plateau**. AAPS **Simple mode** hides all AutoISF settings, so switch
Simple mode off first, in the AAPS preferences. In Simple mode easy tuning is always off.

The settings screen is short, with easy tuning on or off: easy tuning, **Max basal**, **Max IOB**,
**Enable SMB**, and one row for each section. The other SMB switches and limits, UAM, autosens and
the target rules are in the section **SMB and sensitivity**. Nothing was removed.

| Slider | What it means | Left | Right |
|---|---|---|---|
| Rise | how hard the loop acts while glucose climbs | milder | harder |
| Plateau | how hard the loop acts while glucose stays high | milder | harder |

Each slider has nine steps, from −4 to +4. The middle (0) is the start.

**The sliders on the AutoISF screen.** The same two sliders are also on the screen of the plugin
(the first card, **Easy tuning**), so you do not have to go into the settings to move them. The
title of the card says where they stand: *Easy tuning: Rise +2, Plateau 0*, also when the card is
closed. The step is written when you lift your finger, and the loop uses it at its next run. A slider
stays where you put it until you move it again. **Both to 0** puts them back in the middle. With easy
tuning off, the card says so and the sliders do nothing.

**One tap from the main screen.** In the QuickLaunch configuration add the plugin **OpenAPS AutoISF**
(group *APS*) to the toolbar. A tap on it opens the AutoISF screen with the sliders at the top.

**While easy tuning is on:**

- The loop takes the 15 numbers from a table in the code (`AutoIsfEasy.kt`) and the two steps. The
  sections *AutoISF settings* and *SMB delivery settings* are hidden.
- Nothing is written into your settings. **When you switch easy tuning off, the values from the
  full settings apply again, not the sliders.** If you never set them, they are the AutoISF
  defaults, and with those AutoISF does almost nothing.
- The AutoISF weights are used even when the switch *Enable AutoISF weights* is off.
- The log has a line such as `AutoISF easy tuning: rise +1, plateau 0`.
- The analysis card (chapter 2) suggests a step of a slider and not a value: "one step to the left"
  or "one step to the right", with **Apply**. It moves *Rise* to the left after lows that followed a
  fast rise, and *Plateau* to the left after lows or to the right after highs that came from the
  height of glucose. It is always one step. A step can be bigger or smaller than the change the
  analysis would suggest for the value itself, so look at the table below before you apply it.

**The table.** Slider *Rise*:

| Step | −4 | −3 | −2 | −1 | 0 | +1 | +2 | +3 | +4 |
|---|---|---|---|---|---|---|---|---|---|
| bgAccel_ISF_weight | 0.05 | 0.08 | 0.10 | 0.12 | 0.15 | 0.19 | 0.22 | 0.26 | 0.40 |
| pp_ISF_weight | 0.010 | 0.015 | 0.020 | 0.025 | 0.030 | 0.035 | 0.040 | 0.050 | 0.060 |
| bgBrake_ISF_weight | 0.12 | 0.12 | 0.11 | 0.11 | 0.10 | 0.10 | 0.09 | 0.09 | 0.08 |

Slider *Plateau*:

| Step | −4 | −3 | −2 | −1 | 0 | +1 | +2 | +3 | +4 |
|---|---|---|---|---|---|---|---|---|---|
| higher_ISFrange_weight | 0.20 | 0.25 | 0.30 | 0.35 | 0.40 | 0.50 | 0.60 | 0.70 | 0.80 |

*Plateau* moves only the weight for the height of glucose. It starts to act about 1.1 mmol/l
(20 mg/dl) above target. With glucose 2.8 mmol/l (50 mg/dl) above target it makes ISF 8 % stronger
at step −4, 15 % at step 0 and 30 % at step +4. A step above 0 is twice as big as a step below 0.
The factor never goes above the limit `autoISF_max` (40 %): step +2 reaches the limit about
4.7 mmol/l (85 mg/dl) above target, step +4 about 3.3 mmol/l (60 mg/dl) above target.

Fixed, no slider changes them:

| Setting | Value | Note |
|---|---|---|
| autoISF_max | 1.4 | the limit of every factor |
| autoISF_min | 0.7 | |
| lower_ISFrange_weight | 0.3 | |
| dura_ISF_weight | 0.05 | how long a plateau lasts; not on the slider, because on a plateau the height of glucose nearly always decides |
| Blended BG ISF weight | 0.0 | off |
| iob_threshold_percent | 80 % | works only with *SMB on even target* on, as always |
| smb_delivery_ratio_min | 0.5 | at target and below |
| smb_delivery_ratio_max | 0.8 | from 0.2 mmol/l above target |
| smb_delivery_ratio_bg_range | 0.2 mmol/l | |
| smb_max_range_extension | 2 | an SMB of up to 2 × 30 min of basal |

**Read this before you use it:**

- The numbers are a careful start. Nobody has tested them as a dosing for you. Start at 0 / 0, move
  one slider one step at a time, and watch a few days.
- "Milder" means a milder change of ISF. The SMB part is fixed and it is **stronger than plain
  AAPS at every step**: up to 80 % of the insulin needed in one SMB (AAPS: 50 %), and an SMB as big
  as 60 minutes of basal (AAPS: 30 minutes).
- The switches of AutoISF (SMB, UAM, *SMB on even target*, the step rules, ...) stay as you set
  them. Easy tuning changes only the 15 numbers.

For developers: `AutoIsfEasy.kt` (the table), `AutoIsfValues.kt` (the one place that reads the 15
numbers: table or settings), keys `autoISF_easy_mode`, `autoISF_easy_rise`, `autoISF_easy_plateau`,
the rule `AutoIsfVisibility.FULL_SETTINGS` in `core/keys` that hides the full settings.

## 9. Meal dose

A dose of insulin for each main meal, given at the start of the meal with one button, and a
suggestion for that dose from your meals so far. It is off by default, and off means nothing of this
chapter is active.

> **Status:** new, in the branch `meal-dose`; work days and days off (9.3) in the branch
> `meal-dose-days`. It was not yet tested on a phone with a pump.

**Where:** settings of the OpenAPS AutoISF plugin → **Meal dose**: the switch, and one dose each for a
usual breakfast, lunch and dinner (0 to 10 U, 0 = no dose). With the switch on, the AutoISF plugin
screen shows the card **Meal dose**: the choice of the meal and the button **Eating**. Tap the title
of the card to see how it works and the dose of each meal with its suggestion. While that part is
closed, the card says when a new dose is suggested. AAPS Simple mode hides the settings, and in Simple mode the meal
dose is off.

**A short way to the card:** the QuickLaunch buttons on the main screen can open a plugin screen.
Open **Configure QuickLaunch** (the search of the app finds it), scroll down to the plugins and tap
**+** next to **Auto ISF**. It is saved at once. The new button opens the AutoISF screen, and the
card **Meal dose** is at its top. An Eating button of its own on the main screen is planned, see
chapter 4.

### 9.1 The Eating button

1. Pick the meal and the size. The card marks the meal the clock points to (breakfast before 10:30,
   lunch before 15:30, then dinner). The size is **Less** (dose × 0.7), **Usual** or **More**
   (dose × 1.3). With work days and days off kept apart, the card also shows the kind of day, see 9.3.
2. Tap **Eating**. A dialog shows the dose and what will happen. Nothing is given before you confirm.
3. After you confirm, one of two things happens:
    - Glucose is at or above target and does not fall: the dose goes to the pump at once, as a
      normal bolus.
    - Else the dose **waits**. It is checked after every loop run and given as soon as glucose
      allows it, for 60 minutes at most. After that it is dropped. The card shows the waiting dose
      and the button **Cancel the dose**.

| The dose waits when | Detail |
|---|---|
| there is no fresh glucose reading | the newest one is older than 10 minutes, or there is no profile |
| glucose is below target | the temp target if one runs, else the target of the profile |
| glucose is falling | the last 5 minute change is below −0.1 mmol/l (−2 mg/dl) |
| you moved a short time ago | the step rules of chapter 6 slowed the loop down in the last 10 minutes |
| the pump is busy | a bolus is in the queue, or an SMB is being given |
| the loop may not bolus | only for a dose that waited: the loop is not closed, or SMBs are not allowed |

Rules to know:

- **While a dose waits, the loop gives no SMB.** The AutoISF output shows the line
  `meal dose waits for glucose: no SMB`. Temp basals go on. An SMB would be worked out without the
  dose that is about to come.
- A dose that waited is given by the app without a second question. For that the loop must be closed
  and SMBs allowed, as for an SMB. A dose you confirm this moment is a bolus by hand and needs no
  closed loop.
- A dose is never given twice: it is taken out of the store before it goes to the pump. If AAPS or
  the pump refuses it, it is **not** tried again. The card tells you. A dose you confirmed this
  moment and AAPS refused at once (pump disconnected, for example) can be tapped again.
- The check that gives a waiting dose runs after a loop run. Opening the card never starts a bolus.
- Limits: 10 U in code, the max bolus of AAPS, and the limits of the pump.
- A new meal can be started 90 minutes after the last one, not earlier.
- The bolus is in the treatments with a note like `Meal dose: Lunch (Usual)`. No carbs are entered.
- With dose 0 the meal is only noted. Noted meals are used for the first suggestion, see 9.2.
- "Cancel the dose" also drops the meal: it is taken as not eaten.

### 9.2 The suggestion

Each meal is kept with what happened in the **4 hours** after the button. From that the app works
out how much insulin the meal **needed**, which is the insulin that would have brought glucose back
to where it started:

```
need = insulin given in the 4 hours (all boluses, plus basal above the profile, minus basal held back)
     + IOB at the start - IOB at the end
     + (glucose at the end - glucose at the start) / ISF of the profile
```

A meal is **used** for the dose when all of this holds: the size was Usual; glucose did not go below
3.9 mmol/l (70 mg/dl); the step rules did not slow the loop down; no other meal was started in the
4 hours; the glucose readings have no gap longer than 30 minutes; the need is between 0 and 50 U.

| Case | Suggestion |
|---|---|
| Glucose went below 3.9 mmol/l after one of the last 3 meals with the dose of now, and the dose was given | 20 % less, at once |
| Fewer than 5 usable meals | none; the card shows "3 of 5 usual meals for a suggestion" |
| 5 or more usable meals (the newest 7 count) | the aim is a share of the middle need (median), but never more than the smallest need of these meals. The share is 60 % at first; the rise of glucose then moves it between 50 and 80 %, see "The rise moves the share" |
| – the dose is below the aim | up by at most 10 % in one step, and only after 3 usable meals with the dose of now |
| – the dose is above the aim | down by at most 20 % in one step |
| – no dose is set | a first dose: half of the aim |

Doses are whole steps of 0.05 U. A suggestion is only shown, with the reason. **Apply** asks once
more and writes the dose to the settings. **Back to …** puts back the dose before the last Apply.
The meals are kept on the phone only (the newest 60) and are not written into a settings export.

**The first meals.** Leave the dose at 0 and tap **Eating** at every main meal. The button then only
notes the meal, and you give your bolus the way you always do. That bolus counts: the need takes
all insulin of the 4 hours, your own boluses and the SMBs too. A bolus given shortly before the tap
counts as well, through the IOB at the start. After the 4 hours the row of the meal shows a line
like `Last: 25.11., peak 9.8 mmol/l, lowest 5.1 mmol/l, needed 6.40 U`. If the meal is usable, the
count goes up, for example to "1 of 5 usual meals for a suggestion". A meal left out for movement,
a next meal or missing data shows the reason in that line. A meal that was Less or More, or one
with glucose below 3.9 mmol/l, shows the normal line and is just not counted.

The first suggestion is not the first meal. It comes after 5 usable meals of the same meal (with
9.3 also of the same kind of day), so the sixth meal is the first one that can start with a dose
from the card.

**An example** with made-up numbers. Five usual dinners needed 5.5, 6.0, 6.5, 7.0 and 8.0 U.

| Step | Result |
|---|---|
| Middle need (median) | 6.5 U |
| Aim: 60 % of it, and not more than the smallest need (5.5 U) | 3.9 U |
| First suggestion with no dose set: half of the aim | 1.95 U |
| Next suggestions, each after 3 usable meals with the dose of now | 2.15 U, 2.35 U, 2.60 U … up to 3.9 U |

From 1.95 U to 3.9 U there are 8 steps, so at least 24 usable dinners. The aim is worked out again
after every meal, so it moves with your new meals.

**The suggestion and the dose are two numbers.** The suggestion is what the card offers now. It
changes with new meals, and at times there is none: when the dose is at the aim, or, for a step up,
while there are fewer than 3 usable meals with the dose of now. The dose is the number in the
settings, the one the button gives. It never changes on its own, only with **Apply** or when you set
a new one. You can set the dose yourself at any time. The suggestions then start from your number.

**The typical rise.** Under the last meal the row shows a line like
`Typical rise: 3.2 mmol/l, peak after 75 minutes (usual meals: 5)`. The rise is from the glucose at
the button to the highest glucose of the 4 hours. The line gives the middle value of the same meals
the dose is learned from (usable, the newest 7), and the middle time to that highest glucose. Meals
stored by a build before this one have no time, so the line can come without it at first.

**The rise moves the share.** How glucose goes up tells more than the need alone: a fast and early
rise means fast carbs or insulin that came late, a slow and late one means fat and protein, and a
higher rise with the same meal and dose means less sensitivity. One curve cannot tell these apart,
so the rule looks at the middle of at least 3 usable meals **with the dose of now**. What a single
day does differently is the work of AutoISF during the meal.

| The meals with the dose of now show | The share the dose is led to |
|---|---|
| A rise above 3.0 mmol/l (54 mg/dl), glucose highest within 2 hours, and none of the newest meals with this dose below 4.4 mmol/l (80 mg/dl) | 10 points more than the dose is now: at least 70 %, at most 80 % |
| A rise below 1.0 mmol/l (18 mg/dl) | 10 points less than the dose is now, not below 50 %. A dose at or below 50 % stays; it does not go up |
| Glucose highest later than 2.5 hours | a slow meal: the dose does not go up. Above 80 % it comes down to 80 % |
| Anything else, fewer than 3 such meals, or no time of the highest glucose | below 60 %: up towards 60 %. From 60 to 80 %: the dose stays. Above 80 %: down to 80 % |

The rest holds as before: one step up is at most 10 % of the dose, one step down at most 20 %, the
dose is never above the smallest need, and a low comes before everything. The card gives the reason
with the numbers, for example "glucose went up by about 4.1 mmol/l, was highest after 55 minutes and
stayed above 4.4 mmol/l". A dose between 60 and 80 % of the need is not pulled back to 60 %, so a
share the rise has earned is not lost with the next meal. The first dose (no dose set) does not look
at the rise. In the example above the aim would move on from 3.9 U to 4.55 U (70 %) and 5.2 U (80 %)
if glucose kept going up far and early with those doses.

**Read this before you use it:**

- The numbers (60 %, 10 %, 20 %, the 4 hours, the sizes 0.7 and 1.3, and the limits of the rise
  rule) are a careful first guess.
  Nobody has tested them as a dosing for you.
- The app does not know what you eat. It learns your **usual** meal. For a small meal take "Less",
  or do not use the button. If you tap Eating and then do not eat, you have a bolus without food.
- The need is worked out with the basal and the ISF of your profile. If they are wrong, the need is
  wrong too.
- A careful start: leave the dose at 0 for the first meals, see "The first meals" above.

For developers: package `openAPSAutoISF/mealDose`. `MealDoseRules.kt` (when a dose may be given, the
need, the suggestion), `MealDoseEngine.kt` (the flow, behind the interface `MealDosePorts`),
`MealDose.kt` (the app side), `MealDoseCodec.kt` (the store as text). Keys:
`autoISF_meal_dose_enabled`, `autoISF_meal_dose_breakfast`, `autoISF_meal_dose_lunch`,
`autoISF_meal_dose_dinner`; stores, not exported: `autoISF_meal_dose_meals`,
`autoISF_meal_dose_waiting`, `autoISF_meal_dose_undo`. The loop is touched in two places of
`OpenAPSAutoISFPlugin.invoke`: `mealDose.holdsSmb` and `mealDose.afterRun`. Tests:
`MealDoseRulesTest`, `MealDoseCodecTest`, `MealDoseEngineTest` in `commonTest`. The typical rise is
`MealDoseRules.typicalRise` and `MealRise`; the share rule is in `MealDoseRules.learn` (`RiseSignal`,
the constants `SHARE_*`, `RISE_*`, `EARLY_PEAK_MINUTES`, `LATE_PEAK_MINUTES`). A stored result can
have one more field at the end, the minutes to the highest glucose; a build before it reads the meal
without that field.

### 9.3 Work days and days off

A lunch at work and a lunch at home are often not the same meal. With the switch **Work days and days
off** (settings → Meal dose) lunch and dinner get a second dose for days off, and each kind of day is
learned from its own meals. It is off by default.

**Which day is it?** A day is a work day from the moment the Automation action **Work day for the
meal dose** runs, until midnight. Every other day is a day off. So the app needs one Automation rule
from you:

1. Open **Automation** and tap **+** (Add rule).
2. **Task name:** any name, for example "Work". Leave **User action** off and **Enabled** on. A rule
   with User action on runs only when you start it by hand.
3. **Add trigger** → **Sensors & connectivity** → **Location**. Give the place a name, set it with
   **Current Location** (when you are there now) or **Pick from map**, and set the distance in
   metres. It starts at 200 m.
4. Pick the mode **When you are inside the area**. It also works when the arrival was missed. The
   rule then runs again while you are there, every 5 minutes at most. That does no harm: the action
   only notes the time. "When you enter the area named" runs once when you arrive, and the day is
   lost when the phone does not see that moment.
5. **Add action** → **Loop & insulin** → **Work day for the meal dose**. It has no settings.
6. Save with the disk icon at the top.

The Wi-Fi of the office (trigger **WiFi SSID**) or a Bluetooth device (trigger **Connection to
Bluetooth device**) work as a trigger too. The Wi-Fi trigger does not use the location: it looks at
the name of the network the phone is connected to.

**Where the location comes from.** On the Automation screen tap the gear at the top right →
**Location service**. The same setting is in the list of all preferences, under Automation.

| Location service | What it does | Good for |
|---|---|---|
| Use passive location (the start value) | AAPS gets a location only when another app asks for one | not for this rule |
| Use network location | Wi-Fi and mobile cells. Works inside a building. Tens of metres with Wi-Fi around, hundreds of metres with cells only | work inside a building |
| Use GPS location | A few metres outdoors. Inside a building there is often no signal, and then the last place found stays. Needs more battery | work outdoors |

With network or GPS, AAPS asks for a location every 5 minutes. The rule does not look at how exact
a location is, only at the distance to your place. If the rule does not run at work, make the
distance larger or try the other source. AAPS also needs the location permission "all the time".

What to know:

- **Breakfast is not split.** It has one dose on every day. Breakfast at home comes before the phone
  can know that you go to work.
- **On the card,** for lunch and dinner, **Work day** or **Day off** is marked as the phone found
  out. You can tap the other one before you confirm, for example when the phone had no location
  today. The confirmation names the day. Your pick holds for this one meal.
- **The doses:** "Dose for a usual lunch" and "Dose for a usual dinner" are then the doses for work
  days. The two new settings are the doses for days off. They start at 0, so on a day off the meal is
  only noted until you set a dose or apply a first suggestion.
- **Learning:** each kind of day uses only its own meals. Meals from before the switch are not used
  for either kind. They count again when you switch it off. Days off are few, so their first
  suggestion needs some weeks.
- **When the phone is wrong:** with no location on a work day the card shows "Day off" and would take
  that dose. Look at the day in the confirmation.
- **When no rule runs:** Automation runs none of your rules while the loop is suspended or switched
  off, or the pump is disconnected. An arrival in that time is lost with "When you enter the area
  named". "When you are inside the area" runs as soon as rules run again.
- **Check it:** after the rule ran, the Automation screen shows it in its log, and the card marks
  **Work day** for lunch and dinner until midnight, also in the evening at home.
- **Passing your work on a day off:** the rule runs then too, if the phone is inside the area at
  that moment. Tap **Day off** on the card before you confirm.

For developers: `MealDoseRules.day`, `MealDay`, `DoseSlot`. Keys: `autoISF_meal_dose_days`,
`autoISF_meal_dose_lunch_off`, `autoISF_meal_dose_dinner_off`, and `autoISF_meal_dose_work_day_at`
(the time of the action, not exported). The action is `ActionMealDoseWorkDay` in `plugins/automation`.
The stored meals are version 2 now; version 1 from a build before this is still read.

## 10. Basal check

A card that looks through the last days for hours in which only basal worked, and shows for each
hour of the profile whether its basal fits. It only reads: the loop does not use it, and it has no
button that changes the profile. It is off by default.

> **Status:** new, in the branch `basal-check`. The first build ran on a phone and its numbers were
> too large to trust: it also used hours in which the loop was correcting with temp basals. The rule
> on all IOB in 10.1 was added for that. This rule is not yet confirmed on a phone.

**Where:** settings of the OpenAPS AutoISF plugin → **Basal check**: one switch. With the switch on,
the AutoISF plugin screen shows the card **Basal check**, below the analysis card. It starts closed:
tap its title to open it, then tap **Check** to run it; it does not run by itself. AAPS Simple mode hides the setting, and in Simple mode the card is
off.

### 10.1 Which hours count

The check goes through the whole clock hours (00:00 to 01:00, 01:00 to 02:00, …) of the last 7 days.
An hour is **quiet**, and only then used, when all of this is true:

| Rule | Limit |
|---|---|
| no bolus of any kind (SMB, meal dose, by hand) in the hour and before it | 3 hours |
| no carbs, and no meal started with the Eating button, in the hour and before it | 4 hours |
| IOB from boluses at the start of the hour | a quarter of one hour of basal at most |
| all IOB at the start of the hour, from boluses and from temp basals | no more than half an hour of basal above zero or below it |
| no glucose below 3.9 mmol/l (70 mg/dl) before the hour | 3 hours |
| glucose readings in the hour | 10 or more, no gap longer than 15 minutes |
| change of glucose in the hour | 2.0 mmol/l (36 mg/dl) at most; more is not basal |
| the basal of the profile at that time, for the hour and the 3 hours before it | the same as now |

An SMB and a bolus by hand count the same. After a large bolus the limit on IOB makes the wait
longer by itself. With SMBs in the day, quiet hours are mostly at night, and many hours of the day
get no result at all.

**The loop must be quiet too.** A loop corrects with temp basals even when SMBs are off. An hour
that starts with much IOB above zero comes after a high temp basal; one with much IOB below zero
comes after the loop held basal back. In both the loop was already fighting something else than
basal, for example a meal it was not told about, and the hour is not used. For a basal of 0.60 U/h
the limit is 0.30 U above or below zero.

**Why hours were not used.** Under its rows the card says how many of the hours it looked at were
not used, and lists the reasons with the number of hours for each. An hour is counted once, under
the first reason of the list that applies. This shows what keeps the check from saying more: many
hours under "a bolus or an SMB" is normal with SMBs on; many under "the loop was correcting" means
the nights are not calm enough for a basal check.

### 10.2 What a quiet hour says

For a quiet hour the check works out how much insulin the basal of the profile was **short of**:

```
need = change of glucose in the hour / ISF of the profile
     + insulin the loop gave above the profile in the hour
     + IOB at the start of the hour - IOB at its end
```

The change of glucose is the slope of a straight line through all readings of the hour, so one odd
reading at an end does not decide it. The second and third line are the insulin that worked on top
of the profile; with a loop that held basal back they are below zero.

Example: glucose went up by 0.6 mmol/l in the hour, the ISF is 2.5 mmol/l per U, the loop gave
0.03 U above the profile and IOB went from 0.10 U to 0.08 U. The need is 0.24 + 0.03 + 0.02 =
0.29 U: the profile was 0.29 U short in that hour.

**Basal works late.** Of the basal given in one hour, about 8 % works in that hour, 31 % in the next
one, 29 % and 19 % in the two after it (for insulin with its peak at 75 minutes and 6 hours of
action). So the need of a quiet hour belongs to the **three hours before it**. An hour of the
profile gets, for each night, the average of the needs of the three hours after it, and at least two
of those three must be quiet. Autotune of AAPS puts a need on the three hours before in the same
way.

### 10.3 The suggestion

For each hour of the profile the **two newest nights** with a result are used, and none older than
7 days. The card shows both with their date.

| The two nights | The card says |
|---|---|
| both needed more, by over 5 % of the basal | raise by half of the smaller need, 10 % at most |
| both needed less, by over 5 % of the basal | lower by half of the smaller need, 20 % at most |
| both within 5 % of the basal | "The basal of this hour fits." |
| they do not point the same way | "The two nights do not agree." No suggestion. |
| there is only one night | no suggestion yet |

**A low comes first.** Glucose below 3.9 mmol/l in an hour with no bolus for 3 hours, no meal for
4 hours and hardly any IOB from boluses is a low on basal alone. IOB below zero does not rule a low
out, IOB of more than half an hour of basal above zero does. For 3 days the three hours before
it get the suggestion "10 % less", and one night is enough for that. The 3 hours after a low are
never used: the way back up is not basal.

**After a change of the profile** the hours behind it show the old basal and are left out. A new
suggestion for them needs two new nights, so there are always two nights between two steps.

The card lists only the hours that have a night or a low behind them, and says how many hours it
does not list.

**To use a suggestion,** put the value into your profile yourself: **Profile** → **Edit** → tab
**BAS** → change the basal of that hour → **Save** → **Activate**. The new basal is used only after
**Activate**. **Clone** the profile first if you want a way back. Hours next to each other mostly get
a suggestion together, because they share the same quiet hours: change them together. After that
the card leaves these hours and the hours around them out, until two new nights are there.

### 10.4 What it does not know

- **The ISF.** The size of a need comes from the ISF of the profile. With a wrong ISF the direction
  is still right, the size is not. This is one reason for "half" and for the limits of 10 % and 20 %.
- **Movement.** Steps are not looked at. A walk in a quiet hour looks like too much basal.
- **A meal the app was not told about.** With no carbs, no bolus and no Eating button the check
  cannot see a meal. A snack late in the evening with SMBs off looks like too little basal.
- **The sensor.** A low from lying on the sensor looks like a real low, and the first day of a
  sensor can be off.
- **Unusual days.** Illness, alcohol or sport the day before change what the body needs. Two nights
  are few: look at the dates on the card and at the nights themselves before you change the profile.
- **A profile with a percentage or a shift.** Hours of such a time have another basal than now and
  are left out. While such a profile runs now, the older hours are left out.
- **Basal blocks that start inside an hour.** The check takes the basal at the start of each hour.

The numbers (3 and 4 hours, a quarter, half an hour of basal, 5 %, half, 10 %, 20 %, two nights,
7 days) are a careful first guess, not tested dosing.

For developers: package `openAPSAutoISF/basalCheck` - `BasalCheckRules` (every rule and number),
`BasalCheckEngine` (the walk through the hours), `BasalCheck` (the app side), `BasalCheckViewModel`
and `BasalCheckCard`. `InsulinHistory` holds the two history sums the meal dose and the basal check
share. Key: `autoISF_basal_check_enabled`. Tests: `BasalCheckRulesTest`, `BasalCheckEngineTest`.

## 11. Learning

The loop learns from the last 8 weeks what moments like now needed, and uses it in two places. Each
has its own switch, and both are off by default:

- **In a rise of glucose** it makes SMBs stronger or weaker.
- **In a quiet time** it lowers basal. It never raises it.

A "moment like now" is the same time of the day, the same kind of day (work day or day off), and
the same steps and heart rate. No meal has to be entered: a rise is read from the glucose curve.

This is the one part of the fork that changes dosing by itself. It changes no setting and not the
profile. Max IOB, the max SMB minutes, max basal and the limits of AutoISF hold after it, as before.

> **Status:** new, in the branch `learning`. Installed on a phone on 5 December 2026: the settings
> and the card are shown, and the history is read. It has not changed dosing in a loop run yet. The
> rules were checked with unit tests on made-up glucose curves. One rule was changed after the first
> look at real data: weaker SMBs now wait for the check on the past too (chapter 11.4).

**Where:** settings of the OpenAPS AutoISF plugin → **Learning**:

| Setting | What it does |
|---|---|
| Learning adjusts SMB | the SMB part, chapter 11.2 |
| Learning: strongest SMB | the limit for stronger SMBs in percent, 100 to 120, default 110. With 100 SMBs are only made weaker |
| Learning lowers basal | the basal part, chapter 11.3 |

With one of the switches on, the AutoISF plugin screen shows the card **Learning**, below the
analysis card. It starts closed: tap its title to open it. The card only shows. AAPS Simple mode
hides the settings, and in Simple mode the learning is off.

**The first time** the app reads 56 days of history. That takes a while and runs in the background;
the card shows how far it is. After that it reads the new hour once an hour.

### 11.1 Moments like now

For each moment the learning knows this:

| What | How it is read |
|---|---|
| time of the day | the clock of the phone |
| work day or day off | Saturday and Sunday are days off, the other days are work days. If you use the Automation action "Work day for the meal dose" (chapter 9.3), a day with the action is a work day, also on a weekend, and a week day without it by 11:00 is a day off: a holiday or a day at home |
| steps of the last 3 hours | the stored step counts, from the watch or the phone |
| steps of the last 24 hours | the same. Movement makes insulin work better for about a day, so the night after a long walk is not like the night after a day at the desk |
| effort without steps | minutes of the last 3 hours with a heart rate of 1.5 times the usual resting one or more, and fewer than 150 steps in 5 minutes: a bike, weights, or stress |
| resting heart rate | the one of the last night (00:00 to 06:00, the value 9 of 10 readings are above) minus the usual one (the middle one of the 14 nights before). Higher than usual can mean an illness or a bad night |

A value that is not known is left out. Without a watch the learning works from the time and the
kind of day.

Two moments are compared value by value. Each value gives a number between 0 and 1, and the numbers
are multiplied:

| Value | Counts half as much at a distance of about |
|---|---|
| time of the day | 1.8 hours for rises, 2.4 hours for quiet hours |
| kind of day | the other kind counts 0.4 |
| steps of 3 hours | 500 against 2100, or 3000 against 6100 (the square roots are compared) |
| steps of 24 hours | 4000 against 8600, or 10000 against 16700 |
| effort without steps | 24 minutes |
| resting heart rate | 6 beats per minute |
| how fast a rise started | 9 mg/dl in 15 minutes (0.5 mmol/l) |

From 0.3 on, a moment of the past is "like now". A newer moment counts more: one of 21 days ago
counts half. Nothing older than 56 days is used.

The answer for now is the weighted mean of what was right for the moments of the past. Nothing is
fitted, and there is no neural network.

### 11.2 SMB in a rise

**A rise** is glucose that goes up by 0.5 mmol/l (9 mg/dl) or more in 15 minutes, with no step down
in them. For 90 minutes after a low (below 3.9 mmol/l), glucose that goes up is the way back and
not a rise. A new rise starts at the earliest 2 hours after the one before; glucose that goes up
sooner belongs to the same rise.

**How a rise ended** is looked at 4 hours after its start, or when the next rise starts:

| What happened after the peak | It says: the right factor was | It counts |
|---|---|---|
| glucose below 3.9 mmol/l (70 mg/dl) | 80 % of the factor that worked | 3 times |
| glucose below 4.4 mmol/l (80 mg/dl) | 90 % | 2 times |
| none of the others | 100 % | once |
| more than 60 minutes above 10 mmol/l (180 mg/dl), but a fine end | 105 % | once |
| glucose will end more than 1.7 mmol/l (30 mg/dl) above the target, with the IOB that is left counted in | 110 % | once |

A low takes away more than a high adds, and it counts three times. So what the rises say goes down
fast and goes up slowly.

"The factor that worked" matters: a rise in which the learning already gave 108 % and that ended
fine says "108 % was right", not "100 % was right". Without this the learning would learn from its
own work and go in circles.

**The factor for a rise now** is the weighted mean over the rises like it, between 80 % and your
limit. A change of less than 2 % is not made.

| To make SMBs | It needs |
|---|---|
| weaker | 4 rises like this one, **and** a part of the week that is open for weaker SMBs |
| stronger | 8 rises like this one, 5 of them with the AutoISF settings of now, **and** a part of the week that is open for stronger SMBs |

**A part of the week** is one kind of day and four hours of the day, for example "Work day, 12:00
to 16:00". It is opened for stronger SMBs and for weaker SMBs each on their own.

It is open for **weaker** SMBs when the check on the past (chapter 11.4) is good over all parts, and
in this part the guesses for weaker SMBs were closer than "no change". It needs no rises with the
AutoISF settings of now, and a low does not close it.

It is open for **stronger** SMBs when all of this is true:

| Rule | Limit |
|---|---|
| rises in this part in the last 56 days | 12 or more |
| of those, rises with the AutoISF settings of now | 6 or more |
| the check on the past (chapter 11.4) | over all parts the model was closer than "no change" more often than further away, and in this part its guesses for stronger SMBs were closer too |
| no low after a rise in this part | in the last 7 days |

**The AutoISF settings of now.** A rise with weaker settings says nothing about a factor on top of
stronger ones. So each rise is kept with one number for the settings of its time: the 15 AutoISF
numbers (from the settings or from easy tuning), the switch of the AutoISF weights, max IOB and the
two max SMB minutes. After you change one of them, SMBs are not made stronger until there are
enough rises with the new settings: about a week for a meal you eat every day. Rises of the time
before the learning was switched on have no such number. They can make SMBs weaker, but never
stronger.

**Where the factor works.** On the ISF AutoISF has worked out for the loop run, the same way the
factors of AutoISF itself work: 110 % makes the ISF 10 % smaller. The ISF never leaves autoISF_min
and autoISF_max; where AutoISF is at its limit already, nothing is added. The factor works while
the rise goes on: for 2 hours at most, and while glucose is not more than 1 mmol/l (18 mg/dl) under
the highest value of the rise.

It is meant for SMBs. In a loop run that cannot give an SMB the ISF stays as it is: SMBs are off,
the target is odd (with "SMB on even targets"), the IOB is over its limit, or the morning wake gate
is closed.

**What 110 % means.** It is the ISF of the whole loop run, not the size of one SMB. So the
predictions of that run, and a temp basal it sets, are worked out with it too, as with every factor
of AutoISF. Over a whole rise 110 % is about 10 % more insulin. One SMB can change by more than
that, because the ISF also says how far the insulin on board will bring glucose down. Max IOB, the
max SMB minutes and max basal limit each run as before.

**Temp targets and step rules.** While a temp target runs, or "Sport guard" or "Effort protection"
of chapter 6 hold the loop back, the factor is 100 %. A rise with such a time in the 4 hours it is
looked at is not learned from: how it ended says nothing about the factor. For a rise the loop did
not see, the temp target is read from the history. "Longer SMB interval after activity" and
"Morning: SMB only after waking" do not count here: they are on too often, and the learning would
have nothing left to learn from.

### 11.3 Basal in a quiet time

**A quiet hour** is a whole hour of the past with all of this:

| Rule | Limit |
|---|---|
| no fast rise of glucose (as in 11.2) in the hour and before it | 3 hours |
| no carbs, and no meal started with the Eating button, in the hour and before it | 4 hours |
| no glucose below 3.9 mmol/l (70 mg/dl) before the hour | 3 hours |
| glucose readings in the hour | 10 or more, no gap longer than 15 minutes |
| change of glucose in the hour | 2.0 mmol/l (36 mg/dl) at most |
| IOB at the start of the hour | 2 hours of basal at most, above zero or below it |

This is wider than the basal check of chapter 10: an SMB before the hour is allowed, because the
insulin that still works is counted in. But the more IOB, the less the hour counts: with IOB of one
hour of basal it counts half.

For a quiet hour the need is worked out as in chapter 10.2. It is then written as a part of the
basal of the profile: a need of 0.2 U less with a basal of 0.8 U/h is 75 %. No hour says less than
50 % or more than 150 %.

An hour with a low and hardly any IOB (half an hour of basal at most) says 75 % and counts twice.

**The answer for a quiet time now** is the weighted mean over the quiet hours like it.

| The hours say | What happens |
|---|---|
| less than 98 % | basal is lowered to that, 80 % at the lowest |
| 98 % to 102 % | nothing |
| more than 102 % | nothing. The card shows the number. Basal is never raised from here: look at the Basal check |

It lowers basal only when all of this is true:

| Rule | Limit |
|---|---|
| it is a quiet time now | no fast rise of glucose in the last 3 hours |
| quiet hours like now | 8 or more |
| the part of the week is open | 20 quiet hours or more in it, and the check on the past (11.4) was good |
| no temp target runs, and the step rules do not slow the loop down | |
| autosens does not see resistance | its ratio is 1.0 or below |
| glucose now | not more than 1.5 mmol/l (27 mg/dl) above the target |

**How.** The loop run gets a sensitivity ratio, the same way autosens gives one: basal and ISF move
together. With autosens on, the lower of the two ratios is used, never their product, because both
read the same thing from glucose. The log of the loop run then says "Autosens ratio: 0.9" and
"Adjusting basal from … to …".

With the AAPS setting "Sensitivity raises target" on (it is on by default), the target of the run
goes up too, as it does with autosens: 80 % makes a target of 5.5 mmol/l (100 mg/dl) 6.1 mmol/l
(110 mg/dl).

### 11.4 The check on the past

Before the model may change SMBs or lower basal, it has to show on your own past that it is better
than doing nothing.

Each rise and each quiet hour of the last 28 days is guessed from the samples **before its own
day**, never from later ones. The guess is then held next to what was right:

- **closer** than "no change" (100 %): one point for the model,
- **further away**: one point against it.

The card shows both numbers, for all parts of the week together and for each part. A part of the
week is open only when both of these are true:

- over all parts, the model has more points for it than against it,
- in that part, its guesses for the thing that is to be opened (stronger SMBs, weaker SMBs, or less
  basal) were closer than "no change".

A part in which the model never asked for that has shown nothing there, so it stays closed. Being
right about weaker SMBs does not open a part for stronger ones, and the other way round.

Weaker SMBs wait for this check too. A low after a rise is often chance: on the first real data the
guesses for weaker SMBs were further away than "no change" in 8 of 9 rises. So a low now and then
does not make SMBs weaker. A low still closes its part of the week for stronger SMBs for 7 days.

### 11.5 The card

| Line | What it says |
|---|---|
| Model of 12:40: 172 rises and 880 quiet hours. | when the model was last built, and from what |
| Now: … | what the learning did in the newest loop run, and why it did nothing if it did nothing |
| Check on the last 28 days: … | the check of 11.4 over all parts of the week |
| Work day, 12:00 to 16:00 … 108 % | one part of the week: what its samples say on average, how many there are, the check in this part, and whether it is open or what it waits for. A part of rises has one line for stronger SMBs and one for weaker SMBs |

The loop log has one line for each run that starts with `learning:`, next to the line `steps:` of
chapter 6, for example `learning: rise, SMB x1.08 (14 rises like this); ISF 42.0 -> 38.9`.

### 11.6 What it does not know

- **The size of a meal.** A small and a large lunch look the same until glucose shows the
  difference. How fast the rise starts helps a little. The Eating button, when it is used, helps
  more: rises with another size of meal count half.
- **Why glucose goes up.** A meal, stress and a blocked cannula are all "a rise".
- **Meals at odd times.** The learning knows what your Tuesday lunch needs because there were
  many. For a cake at 15:00 there are too few moments like it, and nothing is changed.
- **The kind of day before the action ran.** In the morning of a holiday, before 11:00, a week day
  still counts as a work day.
- **The sensor.** A low from lying on the sensor looks like a real low. For SMBs that only makes
  the learning more careful; for basal it can lower it on such nights by a few percent.
- **Days that are not like the others.** Illness or a change of cannula are not known. The check on
  the past only says that the model was right more often than not.
- **Your settings.** If you change AutoISF settings often, the SMB part mostly waits.
- **Lows from settings you already changed.** After you made AutoISF weaker because of lows, the
  learning still knows those lows for some weeks, and can make SMBs weaker than they need to be.
  Rises with other settings count 0.3, and every sample counts half after 21 days.

The numbers of this chapter (0.5 mmol/l, 4 hours, 80 % to 110 %, 4 and 8 rises, 12 and 6, 7 days,
20 hours, the widths, 21 and 56 days) are a careful first guess, not tested dosing.

For developers: package `openAPSAutoISF/learning` - `LearningRules` (every rule and number),
`ActivitySignals` (steps and heart rate), `LearningEngine` (reading the history, the loop run, the
model), `LearningCodec` (the store), `Learning` (the app side), `LearningViewModel` and
`LearningCard`. In `OpenAPSAutoISFPlugin.invoke` the learning is asked before `autoISF()`
(`learning.before`), the SMB factor goes on `variable_sens` after `loop_smb` (`learning.sens`), and
the basal part goes in as a copy of the autosens result. Keys: `autoISF_learning_smb`,
`autoISF_learning_smb_max`, `autoISF_learning_basal`, and the store `autoISF_learning_samples` and
`autoISF_learning_progress` (not exported). Tests: `LearningRulesTest`, `ActivitySignalsTest`,
`LearningCodecTest`, `LearningEngineTest`.
