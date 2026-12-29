# AutoISF fork: blended BG, meal times, slots and the tuning card

Cadence, a build of AndroidAPS (github.com/Romcoloop/Cadence), changes the **OpenAPS AutoISF** plugin in
four places. Everything else is upstream AndroidAPS.

**New install?** Auto ISF does not run until you take the three steps in
[First start](#first-start).

| What | Where in the app | Off means |
|---|---|---|
| 1. Blended BG for bg_ISF | AutoISF settings → Blended BG ISF weight | weight 0.0 = as upstream |
| 2. Meal times (the windows of the meal slots) | AutoISF settings | no meal time set = as upstream |
| 3. Slots: own values per meal, weekend and night | Slot times + Slot values (slot sections) | switch off = as upstream |
| 4. AutoISF log analysis (the tuning card) | card on the AutoISF plugin screen | reads only; writes on "Apply" |
| 5. Steps and activity | AutoISF settings → Steps and activity | all 5 switches off = as upstream |

All of it is in the branch `main`. **Install builds from `main`.**
Build: GitHub Actions workflow "AutoISF APK" (phone and wear APK; `runTests = true` runs the APS unit
tests first).

> **Before you install a new APK:** Maintenance → Export settings.
> Nothing here changes a value on its own. Every value is set by you: in the settings, or with the
> "Apply" button of the analysis card after a confirmation dialog.
> This is insulin dosing. Change one value at a time, in small steps, and talk to your diabetes team.

**Credits.** The AutoISF algorithm is ga-zelle's, as in upstream AAPS. The step rules of chapter 8
are ported from **OpenAPS AIMI** by MTR93600 (https://github.com/MTR93600/OpenApsAIMI,
`DetermineBasalAIMI2.kt`), with AIMI's thresholds. The blended BG idea (chapter 1) comes from
**Boost**. Everything, this fork included, is AGPL-3.0.

## First start

After the install Auto ISF is **not** running, and nothing on the screen says so. Three steps on the
phone come first. Until step 1 is done, Auto ISF is not even in the list of algorithms: the loop runs
on another one (OpenAPS SMB is the default), and nothing of this manual works.

**Auto ISF is your own choice and your own risk.** The app itself calls it an "experimental algorithm
for advanced users", and AAPS keeps it behind *engineering mode*. The AAPS documentation warns that
engineering mode can break the loop entirely
([Development branch](https://wiki.aaps.app/en/latest/AdvancedOptions/DevBranch.html)). Cadence
keeps this barrier and does not take the step for you. Engineering mode also opens other things that
AAPS keeps for developers, such as Autotune and a few hidden settings. Leave them alone if you do not
know them.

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
**Enable AutoISF** in the *AutoISF settings*. Cadence changes nothing in the dosing until you switch
one of its parts on.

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

## 2. Meal times

Three windows in Slot times: Weekday: breakfast / lunch / dinner time, written as `HH:MM-HH:MM`. They
are the windows of the weekday meal slots (chapter 3). On Saturday, Sunday and in holiday mode the
weekend meal times are used instead, when separate weekend slots are on.

There is no separate factor for the time outside the meals any more (the old *Meal factors outside
meal times*). Outside all slot windows the **global values** are used, and for the night there is the
**Night slot** with its own 15 values. If you want the time between the meals to be milder, change
the global values. With the slots off, the windows do nothing and the loop works as upstream.

## 3. Slots

A slot is a time window with its own copy of the 15 AutoISF numbers: 9 AutoISF values, the IOB
threshold and 5 SMB delivery values. Inside the window the loop uses the values of the slot, outside
all windows the global values. The on/off switches of AutoISF (SMB, UAM, autosens, …) stay global.

### 3.1 The seven slots

| Slot | Used on | Window set in |
|---|---|---|
| Breakfast, Lunch, Dinner | Monday to Friday | Slot times → Weekday: breakfast / lunch / dinner time |
| Breakfast, Lunch, Dinner (weekend) | Saturday, Sunday, holiday mode | Slot times → Weekend: breakfast / lunch / dinner time |
| Night | every day | Slot times → Night time (every day) |

- The slot is chosen **by the clock only**, once at the start of every loop run. Entering carbs does
  not change the slot.
- The night may go over midnight, for example `23:00-05:30`. The end of a window is not included: at
  `08:00` the breakfast window `05:30-08:00` is already over.
- An empty window means the slot is not used.
- Where a meal window and the night window overlap, **the meal wins**. Where two meal windows
  overlap, the first one in the order breakfast → lunch → dinner wins.
- Saturday and Sunday use the weekend slots. On a weekday the weekend slots are used while
  **Holiday or vacation** is on.

| Switch | Off |
|---|---|
| Use meal slot settings | Behaviour exactly as without slots: global values everywhere. |
| Separate weekend slots | The weekday slots and weekday meal times are used every day. |
| Holiday or vacation | Weekend slots only on Saturday and Sunday. |

### 3.2 Where the settings are

All in the settings of the OpenAPS AutoISF plugin, in this order:

1. **AutoISF settings** and **SMB delivery settings**: the global values. No times here.
2. **Slot times**: the one place for every time.
   - Use meal slot settings
   - Weekday: breakfast / lunch / dinner time
   - Separate weekend slots
   - Weekend: breakfast / lunch / dinner time – shown while separate weekend slots are on
   - Night time (every day)
   - Holiday or vacation, and "Holiday or vacation ends on" (`YYYY-MM-DD`). With a date, the switch
     turns itself off the day after that date. Without a date you switch it off by hand.
   - **Copy global values to the night slot** – writes the global values into the **night slot
     only**. The meal slots and the night time are not changed. A good start for the night: copy,
     then make the values milder by hand (chapter 5).
   - **Copy global values to all slots** – writes the global values into **all seven** slots. Values
     already in the slots are lost. Good once, at the very start.
   - **Copy weekday slots to weekend** – writes the weekday breakfast / lunch / dinner values into
     the weekend slots. The weekday slots are not changed. Windows are never copied.
3. **Slot values**, seven sections in a fixed order: *Breakfast (weekday)*, *Lunch (weekday)*,
   *Dinner (weekday)*, *Breakfast (weekend)*, *Lunch (weekend)*, *Dinner (weekend)*, *Night (every
   day)*. Each has the 15 values of its slot. A section is hidden while its switch is off.

The settings screen has only two levels (plugin screen, section), so the sections follow each other
in a row; they cannot be nested.

### 3.3 First setup, in a safe order

A new slot starts with factory values (`autoISF_max` 1.0, all weights 0.0). Such a slot would run
almost without AutoISF. So fill a slot **before** you give it a window.

1. Use meal slot settings → on.
2. If the weekday slots are still equal to the global values: **Copy global values to all slots**.
   If you have already tuned the weekday slots: **do not** press it. Use **Copy weekday slots to
   weekend** instead, and **Copy global values to the night slot** for the night (then make the
   night milder, chapter 5 has the values).
3. Set the weekday meal times (Slot times) if they are not set yet.
4. Separate weekend slots → on, set the weekend meal times, for example `07:00-10:00`, `12:00-15:00`,
   `18:00-21:00`.
5. Night time, for example `23:00-05:30` – only once the Night slot has values.
6. Leave the values as they are for a few days. The point is to get log lines with slot names first,
   so the analysis can compare the slots.

### 3.4 Checking what the loop did

Every run writes one line into the AutoISF debug output (OpenAPS AutoISF tab, and the log files):

```
AutoISF slot: Dinner-weekend (18:00-21:00, weekend)
AutoISF slot: Night (23:00-05:30, weekday)
AutoISF slot: none, global values (holiday)
```

The first word after `slot:` is the slot (`Breakfast`, `Lunch`, `Dinner`, `Breakfast-weekend`, …,
`Night`, or `none`). In the brackets: the window, and the kind of day (`weekday`, `weekend` or
`holiday`; `holiday` means "Holiday or vacation" was on).

## 4. The tuning card: AutoISF log analysis

The card on the AutoISF plugin screen reads the log files on the phone (`AndroidAPS.log` and the
zipped older ones) and shows what AutoISF did in **the last hours**, whatever happened in them. It
never changes a value by itself.

### 4.1 Controls

- **Hours:** a slider from 1 to 24 hours, and two quick buttons **3 h** and **6 h**. You do not type
  anything. The label shows the chosen hours. Changing it clears the result on screen.
- **Analyze** runs it.
- The time looked at is the chosen hours before now. There are no meal times, no choice of a slot and
  no search for a meal: simply the last hours, with everything in them.
- **The slot:** if all runs of these hours were run with the values of one slot (the log lines say
  `AutoISF slot: Lunch`, ...), the card knows that slot, and **Apply** writes to it. If the loop used
  more than one set of values (two slots, a slot and the global values) there is **no suggestion**,
  because there is no single setting to compare with. The same when the runs have no slot line (the
  slots were off, or an older build) and when the slot is switched off now.
- The result stays on screen until you change the hours or press Analyze again.

### 4.2 What it shows

The title says which slot it is (or *Last 6 h* when there is no single slot) and from when to when.

**Facts:** the peak (BG, time, how far above target), minutes above target +2 and +4 mmol/l, minutes
below 3.9, BG above target at the end, SMB count and units, how often `autoISF_max` cut the factor,
how often the SMB was as big as maxBolus allowed, the factor that drove ISF most.

**Values in use now:** all 15 AutoISF and SMB delivery numbers the loop uses now (the values of the
slot of the last run, or the global ones). Where the rules suggest a change, the line shows it:
`1.60 → 1.50`.

**Events:** every SMB in these hours that was followed by a low (below 3.9) within 3 hours, or by a
predicted low that stopped SMBs (`minGuardBG`), with the factor that drove that SMB.

If there are less than 6 loop runs in the chosen hours, the card says so. If the log does not cover
all of the time (the loop stopped, the log began late) or a temp target was active, the facts are
shown with a note, but there is **no suggestion**.

### 4.3 How a suggestion is made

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

### 4.4 How to tune with it

1. A few hours are a sample of one. A meal can go wrong because of the carbs, a walk, a late bolus or
   a sensor. Do not change a value because of one bad time. Look at the same part of the day on the
   next days and change something only when the same thing repeats.
2. Choose the hours so that they fit one slot: for a lunch slot of 11:30–14:00 look at 3 hours at
   about 14:30. A longer time mixes slots, and then there is no suggestion.
3. Apply one suggestion, then watch the next days.
4. Lows always win over highs: a slot with lows gets less insulin first, even when it also has highs.
5. There are no statistics over many days, no whole-day view and no history of the changes. Write
   down what you changed (the log also has a line for each Apply).

## 5. Starting values

The table shows the global values of the author's own setup, read from his log of 2026-10-27 (14:09),
next to the AutoISF defaults. They are **one person's values**, not a recommendation for anyone else;
the point is that the slots start from the same numbers and only differ where the analysis says so.

| Setting | Author (global) | AutoISF default | Note |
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

Starting values for the slots, until the analysis says otherwise:

| Slot | Start with |
|---|---|
| Breakfast, Lunch, Dinner (weekday) | the values you have tuned; they stay as they are |
| … (weekend) | Copy weekday slots to weekend |
| Night | Copy global values to the night slot, then milder: `autoISF_max` 1.4, `bgAccel_ISF_weight` 0.15, `smb_delivery_ratio` 0.4 / min 0.5 / max 0.7, `smb_max_range_extension` 3. You sleep, so the loop should have less room, not more. |

## 6. What is planned

1. Night metrics in the analysis: lowest BG, the course 23:00 → 03:00 → morning, and a clear line
   between "the basal in the profile is wrong" and "an AutoISF value should change".
2. Suggestions per slot from a small rule table (peak, time to peak, lows early / late), with history
   and "Undo".
3. Automatic small changes with hard limits in code, after enough meals (3 of the last 5), with a
   global off switch. Weekend slots only after 10 meals.
4. Optional "Explain with Claude": the app sends only the summary and the suggestion, never raw logs,
   and the model never decides a dose.
5. Later ideas: steps and heart rate from the watch as an activity signal (log first, act later),
   a manual stress / sick-day mode with its own 15 values.

## 7. For developers

- `plugins/aps/.../openAPSAutoISF/BlendedBg.kt` – chapter 1. `MealWindows.kt` – windows, "over
  midnight".
- `AutoIsfSlots.kt` – the slots, the selection, holiday mode and the copy buttons. `AutoIsfSlotsTest`
  covers the selection rules.
- Keys: `autoISF_slot_<slot>_<value>` in `DoubleKey` / `IntKey`, windows `autoISF_meal_window_*` in
  `StringKey`, switches in `BooleanKey`. The weekend keys end in `_we_`, the night keys in `_night_`.
  The three weekday slots keep the keys from phase 1, so an update needs no migration.
- `logAnalysis/AutoIsfLogParser.kt` – one run per `Result: RT(...)` line, settings from the
  `OapsProfileAutoIsf(...)` line. `AutoIsfLogAnalyzer.kt` – statistics, events and the rule table of
  4.3. `AutoIsfRecentAnalyzer.kt` – the numbers of the last hours. `AutoIsfLogAnalysis.kt` – the analysis and
  "Apply".
- The unit tests of the APS module run in the "AutoISF APK" workflow with `runTests = true`. The
  preference schema snapshot (`app/src/testFull/resources/prefs-schema.txt`) is kept by hand and
  sorted.

## 8. Steps and activity

Five switches in AutoISF settings → **Steps and activity**. All are off; off = as upstream. The rules
are ported from OpenAPS AIMI (MTR93600/OpenApsAIMI, AGPL-3.0) and **only reduce**: they never add an
SMB or basal. Without step data nothing fires.

| Switch | What it does |
|---|---|
| Use the phone as step source | Picks **one** source for all step rules, never a mix. **On:** only the phone's step sensor. The phone also stores its steps in the database the way a watch does (5/10/15/30/60/180 minute rows, once a minute), so the upstream automation trigger "Steps count" works without a watch. Needs the **Physical activity** permission; the app asks for it in the permissions sheet. **Off:** only the steps sent by your watch. If the chosen source has no fresh data (under 15 minutes old), the step rules do nothing; there is no silent switch to the other source. A watch sends its 10 and 15 minute values as single 5 minute blocks; the app adds the blocks up, so both sources read the same way. A watch counts finished 5 minute blocks, so its newest value can be up to 5 minutes old. |
| Sport guard | Three levels from the steps (mild, guard, long). While you move: temp basal **0 %**, SMB 0 (mild: SMB × 0.8). After you stop: a short hold, then SMB and temp basal come back to 100 % slowly (30 to 120 minutes). The step limits of the levels are five settings under the switch (see 8.1). |
| Longer SMB interval after activity | After > 1500 steps in 3 h with BG < 120 mg/dl (6.7) at least 10 min between SMBs; while still moving (> 100/5 min and > 500/30 min, last SMB older than 20 min) at least 15 min. |
| Morning: SMB only after waking | Between the start and end hour (default 03:00–10:00) **no SMB until N steps are counted within one hour** (default 150, a setting). While asleep a dawn rise is corrected by temp basal only (as with SMB off). Waking is a latch: once open, the gate stays open until the end hour, also while sitting still at breakfast. Outside the window the latch is reset. Without step data nothing is blocked. Steps do not tell dawn from a meal; they tell sleep from being awake. Once awake, the rise shape (acce_ISF) and a declared meal decide. |
| Effort protection | From 25 steps/min the SMB gets smaller, at a brisk walk (40/min and more) down to ×0.45. After the walk the protection fades over 30 min (a short walk) up to 120 min (30+ min of walking). A short burst (5 minute window only) reduces the SMB now but does not start the long protection; that needs the 15 minute window. |

The loop log has a line `steps: steps (watch) 5m=… 10m=… 30m=… 60m=… 180m=…; …` (`phone` when the phone is the source; all windows are sums) and the reason carries
`afterglow …` and `sport guard: …` (see 8.1), `effort x0.62: SMB 0.80 -> 0.40U` or `Waiting …`.

A safe start: first only the step source (the switch **Use the phone as step source**), look at the step graph and the `steps:` log
line for a day or two. Then **Effort protection** (the mildest, gradual), then **Sport guard**. The
upstream automation with the trigger "Steps count" + the action "Start temp target" replaces AIMI's
"target 130 while active" rule, so that rule is not here.

For developers: `openAPSAutoISF/steps/` – `StepBuckets.kt` (minute buckets, window sums),
`PhoneStepCounter.kt` (interface; `AndroidPhoneStepCounter` in androidMain, iOS and desktop answer
"not available"), `AutoIsfSteps.kt` (store to the database, read, memory), `StepsActivityRules.kt`,
`EffortActivityBelief.kt` and `WakeGate.kt` (pure rules, tests in `commonTest`). `determine_basal` takes
`steps_activity: StepsActivity`. Keys `autoISF_steps_*` in `BooleanKey` and `IntKey`. `AutoIsfSteps.windows` picks the source (`StepSource`) and turns watch blocks into sums (`StepWindows.fromWatch`). The sport guard is `ActivityAfterglow.kt`
(pure, with its memory kept in `AutoIsfSteps`); the temp basal limit runs after the dosing in
`DetermineBasalAutoISF.limitBasalBySteps`.

### 8.1 Sport guard in detail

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
