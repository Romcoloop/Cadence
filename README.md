# Cadence: AutoISF with a tuning card

Cadence is a build of AndroidAPS with changes to the **OpenAPS AutoISF** plugin: blended BG for
bg_ISF, an **AutoISF log analysis** card that suggests settings from the phone's logs, and **easy
tuning** (two sliders instead of the 15 AutoISF numbers, off by default). Nothing changes a value on
its own.

**First start.** Auto ISF is your own choice and your own risk. AAPS keeps it behind *engineering
mode*, and Cadence keeps that barrier. After the install Auto ISF is not in the list of algorithms,
the loop runs on another one, and nothing on the screen says so. Three steps on the phone come first:
a file with the name `engineering_mode` in the folder `extra` of the AAPS directory, Auto ISF chosen
in the Configuration, and Simple mode off. The manual has them at its start:
[First start](docs/autoisf-fork.md#first-start) · [Prvé spustenie](docs/autoisf-fork.sk.md#prvé-spustenie).

* **Manual:** [docs/autoisf-fork.md](https://github.com/Romcoloop/Cadence/blob/main/docs/autoisf-fork.md)
  (English) · [docs/autoisf-fork.sk.md](https://github.com/Romcoloop/Cadence/blob/main/docs/autoisf-fork.sk.md) (slovensky)
* **New, in the branch `meal-dose`, not yet tested on a phone:** the **meal dose**, an "Eating" button
  with a dose for each main meal and a suggestion for that dose (off by default) - see chapter 9 of
  the manual.
* **New, in the branch `basal-check`, not yet confirmed on a phone:** the **basal check**, a card
  that looks for hours with basal alone and shows whether the basal of the profile fits (off by
  default, it only reads) - see chapter 10 of the manual.
* **New, in the branch `learning`, on a phone since 5 December 2026, no change of dosing seen yet:**
  **learning**. The loop learns from the last 8 weeks how strong SMBs should be in a rise of glucose,
  and when a quiet time needs less basal. It is the one part that changes dosing by itself once it is
  switched on, inside the limits of the loop (two switches, both off by default) - see chapter 11 of
  the manual.
* **Branch to build and install:** `main` (workflow "AutoISF APK" under Actions). It also has step
  counting with the phone and three step rules from OpenAPS AIMI (sport guard, SMB spacing after
  activity, effort protection), all off by default - see chapter 6 of the manual.
* Everything else is upstream AndroidAPS, see below. Use it at your own risk, as with any AAPS build.

## How this fork is checked

The author checks the code himself: he uses this build every day, and he adds changes and improvements
step by step. The code is also checked by the unit tests of the APS module and by building the app.
Nobody has verified its dosing in a clinical way, and it is not an approved medical product. Read the
code and the manual before you use it.

## Credits and licence

* **AutoISF** algorithm: ga-zelle (autoISF for AndroidAPS), as shipped in upstream AAPS.
* **Step rules** (sport guard, SMB spacing after activity, effort protection, morning gate): ported from **OpenAPS AIMI** by MTR93600 (https://github.com/MTR93600/OpenApsAIMI),
  file `DetermineBasalAIMI2.kt`. The thresholds are AIMI's; the port lives in
  `plugins/aps/.../openAPSAutoISF/steps/`.
* **Blended BG** for bg_ISF: the idea comes from **Boost** (blended BG for the ISF ratio).
* Everything else: nightscout/AndroidAPS and its contributors.

All of it, this fork included, is licensed under **AGPL-3.0**, so the source stays public.

---

# AAPS
* Check the wiki: https://wiki.aaps.app
* Want to contribute? Please read [CONTRIBUTING.md](CONTRIBUTING.md) first — note that AI-generated pull requests are not welcome.
*  Everyone who’s been looping with AAPS needs to fill out the form after 3 days of looping  https://docs.google.com/forms/d/14KcMjlINPMJHVt28MDRupa4sz4DDIooI4SrW0P3HSN8/viewform?c=0&w=1

[![Support Server](https://img.shields.io/discord/629952586895851530.svg?label=Discord&logo=Discord&colorB=7289da&style=for-the-badge)](https://discord.gg/4fQUWHZ4Mw)

[![CircleCI](https://circleci.com/gh/nightscout/AndroidAPS/tree/master.svg?style=svg)](https://circleci.com/gh/nightscout/AndroidAPS/tree/master)
[![Crowdin](https://d322cqt584bo4o.cloudfront.net/androidaps/localized.svg)](https://translations.aaps.app/project/androidaps)
[![Documentation Status](https://readthedocs.org/projects/androidaps/badge/?version=latest)](https://wiki.aaps.app/en/latest/?badge=latest)
[![codecov](https://codecov.io/gh/nightscout/AndroidAPS/branch/master/graph/badge.svg?token=EmklfIV6bH)](https://codecov.io/gh/nightscout/AndroidAPS)

DEV: 
[![CircleCI](https://circleci.com/gh/nightscout/AndroidAPS/tree/dev.svg?style=svg)](https://circleci.com/gh/nightscout/AndroidAPS/tree/dev)
[![codecov](https://codecov.io/gh/nightscout/AndroidAPS/branch/dev/graph/badge.svg?token=EmklfIV6bH)](https://codecov.io/gh/nightscout/AndroidAPS/tree/dev)

<img src="https://cdn.iconscout.com/icon/free/png-256/bitcoin-384-920569.png" srcset="https://cdn.iconscout.com/icon/free/png-512/bitcoin-384-920569.png 2x" alt="Bitcoin Icon" width="100">

3KawK8aQe48478s6fxJ8Ms6VTWkwjgr9f2
