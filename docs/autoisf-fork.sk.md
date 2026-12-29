# AutoISF fork: blended BG, ladiaca karta a Easy tuning

Cadence, zostavenie AndroidAPS (github.com/Romcoloop/Cadence), mení plugin **OpenAPS AutoISF** na ôsmich
miestach. Všetko ostatné je upstream AndroidAPS.

**Nová inštalácia?** Auto ISF nebeží, kým nespravíš tri kroky z časti
[Prvé spustenie](#prvé-spustenie).

| Čo | Kde v appke | Vypnuté znamená |
|---|---|---|
| 1. Blended BG pre bg_ISF | AutoISF settings → Blended BG ISF weight | váha 0,0 = ako upstream |
| 2. AutoISF log analysis (ladiaca karta) | karta na obrazovke pluginu AutoISF | len číta; zapisuje po „Použiť“ |
| 3. Kroky a aktivita | AutoISF settings → Steps and activity | všetkých 5 prepínačov vypnutých = ako upstream |
| 4. SMB vždy s akýmkoľvek senzorom | AutoISF settings → SMB always with any sensor | prepínač vypnutý = ako upstream |
| 5. Easy tuning: dva posuvníky namiesto 15 čísel | nastavenia pluginu AutoISF → Easy tuning | prepínač vypnutý = platí plné nastavenie |
| 6. Dávka pri jedle: tlačidlo „Eating“ s dávkou pre každé hlavné jedlo (nové, vetva `meal-dose`) | AutoISF settings → Meal dose a karta na obrazovke pluginu AutoISF | prepínač vypnutý = ako upstream |
| 7. Kontrola bazálu: hodiny so samotným bazálom ukážu, či bazál v profile sedí (nové, vetva `basal-check`) | AutoISF settings → Basal check a karta na obrazovke pluginu AutoISF | prepínač vypnutý = bez karty; len číta |
| 8. Učenie (Learning): z posledných týždňov sa učí, aké silné majú byť SMB pri vzostupe a kedy pokojný čas potrebuje menej bazálu (nové, vetva `learning`) | AutoISF settings → Learning a karta na obrazovke pluginu AutoISF | oba prepínače vypnuté = ako predtým |

Všetko je vo vetve `main`. **Inštaluj buildy z `main`.**
Build: GitHub Actions workflow „AutoISF APK“ (APK pre telefón aj hodinky; `runTests = true` najprv
spustí unit testy modulu APS).

> **Pred inštaláciou nového APK:** Maintenance → Export settings.
> Nič tu nemení nastavenie ani profil samo. Každú hodnotu nastavuješ ty: v nastaveniach alebo
> tlačidlom „Použiť“ v karte analýzy po potvrdení.
> Jedna časť po zapnutí mení **dávkovanie** sama: Učenie (kapitola 11). Pracuje v pevných hraniciach
> a predvolene je vypnutá.
> Ide o dávkovanie inzulínu. Meň jednu hodnotu naraz, po malých krokoch, a konzultuj so svojím
> diabetologickým tímom.

**Autorstvo.** Algoritmus AutoISF je od ga-zelle, ako v upstream AAPS. Pravidlá krokov v kapitole 6
sú prevzaté z **OpenAPS AIMI** od MTR93600 (https://github.com/MTR93600/OpenApsAIMI,
`DetermineBasalAIMI2.kt`), s prahmi z AIMI. Nápad blended BG (kapitola 1) je z **Boostu**. Všetko,
vrátane tohto forku, je pod licenciou AGPL-3.0.

## Prvé spustenie

Po inštalácii Auto ISF **nebeží** a appka to nikde nenapíše. Najprv treba tri kroky v telefóne. Kým
nie je hotový krok 1, Auto ISF nie je ani v zozname algoritmov: loop beží na inom (predvolený je
OpenAPS SMB) a z tohto manuálu funguje len kapitola 7.

**Auto ISF je tvoja vlastná voľba a tvoje vlastné riziko.** Appka ho sama opisuje ako „experimental
algorithm for advanced users“. AAPS ho dovolí zapnúť len vo vývojovej verzii a len s *engineering
mode*. Dokumentácia AAPS upozorňuje, že engineering mode môže loop úplne rozbiť
([Development branch](https://wiki.aaps.app/en/latest/AdvancedOptions/DevBranch.html)). Cadence
žiada len engineering mode, lebo sleduje aj ostré vydania AAPS. Túto zábranu necháva a tento krok
za teba nespraví. Engineering mode otvára aj ďalšie veci, ktoré má AAPS pre vývojárov, napríklad
Autotune a pár skrytých nastavení. Ak ich nepoznáš, nechaj ich tak.

1. **Engineering mode.** Do priečinka `extra` v priečinku AAPS v telefóne daj súbor s názvom
   `engineering_mode`. Rozhoduje len názov: súbor môže byť prázdny a názov nesmie končiť na `.txt`
   ani na nič iné. Najľahšie je skopírovať tam hocijaký malý súbor a premenovať ho. Potom appku
   zavri cez **Exit** v bočnom menu a spusti ju znova: do priečinka sa pozrie len raz, po štarte.

   Ak priečinok `extra` nevidíš: **Maintenance → AAPS directory** ukáže zvolený priečinok a ťuknutím
   ho vyberieš. Priečinok `extra` v ňom potom vytvor sám.
2. **Vyber Auto ISF.** Bočné menu → **Configuration** → **APS** → **Auto ISF**. Ak v zozname nie je,
   krok 1 sa nepodaril: skontroluj názov súboru a priečinok, potom daj **Exit** a spusti appku znova.
3. **Vypni Simple mode.** **Settings** (ozubené koliesko) → **General** → **Simple mode**. Po novej
   inštalácii je zapnutý a koliesko je vtedy preškrtnuté. V Simple mode sú nastavenia Cadence skryté
   a platia predvolené hodnoty: nič sa nedá zapnúť.

Po týchto krokoch beží Auto ISF s predvolenými hodnotami. Jeho váhy ostávajú vypnuté, kým si
nezapneš **Enable AutoISF** v sekcii *AutoISF settings* alebo Easy tuning (kapitola 8). Cadence
v dávkovaní nemení nič, kým si niektorú jeho časť nezapneš.

## 1. Blended BG

`bg_ISF` sa bežne pozerá len na aktuálnu BG, takže pri rýchlom raste reaguje neskoro. Pri váhe nad 0
sa BG použitá pre `bg_ISF` posunie nahor o časť rastu, ktorý parabola očakáva v najbližších
20 minútach: `BG + váha × (predikovaná BG − BG)`. Nápad je z Boostu.

Pravidlá v kóde (`BlendedBg.kt`):

- len keď je fit paraboly dobrý (korelácia ≥ 0,9, rovnaký limit ako acce_ISF),
- len na cieli alebo nad ním a len keď BG rastie; pri klesaní sa vždy použije skutočná BG,
- posun je obmedzený na 36 mg/dl (2 mmol/l), váha na 0,5,
- mení len `bg_ISF`; `acce_ISF`, `pp_ISF` a `dura_ISF` sa ho nedotýkajú,
- výsledný ISF je stále obmedzený `autoISF_min` / `autoISF_max`.

V logu sú riadky `bgBlend`. Opatrný štart je váha 0,1–0,2.

Hodnoty AutoISF a SMB delivery sú jedna sada a loop ju používa celý deň. Staršie zostavenia mali
sloty jedál (vlastné hodnoty pre raňajky, obed, večeru, víkend a noc, vyberané podľa hodín). Boli
odstránené: hodnoty uložené v slotoch sa už nepoužívajú.

## 2. Ladiaca karta: AutoISF log analysis

Karta na obrazovke pluginu AutoISF číta log súbory v telefóne (`AndroidAPS.log` a staršie
zazipované) a ukazuje, čo AutoISF robil v **posledných hodinách**, nech sa v nich stalo čokoľvek.
Sama nikdy žiadnu hodnotu nemení. Karta je na začiatku zbalená do jedného riadku: otvoríš ju
ťuknutím na jej názov.

### 2.1 Ovládanie

- **Hodiny:** posuvník od 1 do 24 hodín a dve rýchle tlačidlá **3 h** a **6 h**. Nič nepíšeš.
  Popisok ukazuje zvolené hodiny. Zmena zmaže výsledok na obrazovke. Rýchle tlačidlo analýzu
  rovno spustí.
- **Analyze** ju spustí pre hodiny z posuvníka.
- Vo výsledku je ako prvé to, čo zmeniť. Fakty o hodinách, používané hodnoty a SMB pred poklesom
  sú pod **Details**.
- So zapnutým Easy tuningom (kapitola 8) je návrhom jeden krok posuvníka a **Apply** posuvník
  posunie.
- Skúmaný čas sú zvolené hodiny pred teraz. Žiadne časy jedál ani hľadanie jedla: jednoducho
  posledné hodiny so všetkým, čo v nich je.
- **Použiť** zapisuje do nastavení AutoISF.
- Ak teraz uložené nastavenia nie sú tie, s ktorými bežal posledný beh loopu (nastavenie sa zmenilo
  po tom behu, alebo je beh zo staršieho zostavenia, ktoré použilo slot jedla), **návrh nie je**:
  vychádzal by zo zlého čísla. Spusti analýzu znova po ďalšom behu loopu.
- Výsledok ostáva na obrazovke, kým nezmeníš hodiny alebo znova nestlačíš Analyze.

### 2.2 Čo ukazuje

Nadpis povie skúmané hodiny (*Last 6 h*) a od kedy do kedy.

**Fakty:** vrchol (BG, čas, o koľko nad cieľom), minúty nad cieľom +2 a +4 mmol/l, minúty pod 3,9,
BG nad cieľom na konci, počet a jednotky SMB, ako často `autoISF_max` orezal faktor, ako často bol
SMB taký veľký, ako dovolil maxBolus, faktor, ktorý najčastejšie riadil ISF.

**Hodnoty, ktoré sa teraz používajú:** všetkých 15 čísel AutoISF a SMB delivery, ktoré loop teraz
používa. Tam, kde pravidlá navrhujú zmenu, ju riadok ukazuje: `1.60 → 1.50`.

**Udalosti:** každý SMB z týchto hodín, po ktorom do 3 hodín prišla hypo (pod 3,9) alebo
predikovaná hypo, ktorá zastavila SMB (`minGuardBG`), s faktorom, ktorý ten SMB riadil.

Ak je vo zvolených hodinách menej než 6 behov loopu, karta to povie. Ak log nepokrýva celý čas (loop
stál, log začal neskoro) alebo bol aktívny temp target, fakty sa ukážu s poznámkou, ale **bez
návrhu**.

### 2.3 Ako vzniká návrh

Pravidlá, žiadny model, a vidia len zvolené hodiny. Z menej než 2 hodín behov s rovnakými
nastaveniami sa nenavrhne nič a zmena nastavenia v tom čase začína nové obdobie. Každý návrh má
vlastné tlačidlo **Použiť**. Vychádzajú z tých istých pár udalostí, preto používaj **jeden po
druhom** a sleduj.

*Priveľa inzulínu* – keď boli aspoň 2 hypo po SMB, alebo viac než 4 % času pod 3,9, alebo dosť
predikovaných hypo: pozrú sa SMB pred hypo. Ak aspoň polovica z nich …

| … bola | návrh |
|---|---|
| orezaná cez `autoISF_max` | `autoISF_max` − 0,1 |
| riadená acce_ISF | `bgAccel_ISF_weight` × 0,8 |
| riadená bg_ISF | `higher_ISFrange_weight` × 0,8 |
| na maxime SMB delivery ratio | `smb_delivery_ratio_max` − 0,1 |
| taká veľká, ako dovolil maxBolus | `smb_max_range_extension` − 1 |

*Primálo inzulínu* – len keď nebola vôbec žiadna hypo ani udalosť, viac než 25 % času nad 10 mmol/l
a aspoň 24 behov vysoko s predikciou stále nad cieľom:

| … | návrh |
|---|---|
| `autoISF_max` orezal faktor v ≥ 30 % týchto behov | `autoISF_max` + 0,1 |
| inak ich v ≥ 30 % riadil bg_ISF | `higher_ISFrange_weight` × 1,1 |

Každý návrh uvádza počet udalostí, hodnotu pred a po a jeden dôvod. **Použiť** sa najprv spýta
(dialóg povie, že návrh je z pár hodín), zapíše hodnotu a odmietne, ak sa hodnota medzitým zmenila.
Hodnoty sú orezané na limity nastavenia.

### 2.4 Ako s tým ladiť

1. Pár hodín je vzorka jedna. Jedlo môže dopadnúť zle kvôli sacharidom, prechádzke, neskorému
   bolusu alebo senzoru. Nemeň hodnotu kvôli jednému zlému času. Pozri sa na tú istú časť dňa aj
   v ďalšie dni a zmeň niečo, len keď sa to isté opakuje.
2. Hodiny zvoľ podľa toho, na čo sa pozeráš: pri obede o 12:00 pozri 3 hodiny okolo 15:00.
   Hodnoty sú celý deň rovnaké, takže zmena kvôli obedu pôsobí aj pri raňajkách, večeri a v noci.
3. Použi jeden návrh a sleduj ďalšie dni.
4. Hypo vždy vyhrávajú nad hyper: keď sú hypo, daj najprv menej inzulínu, aj keď sú aj vysoké
   hodnoty.
5. Nie sú tu štatistiky z viacerých dní, pohľad na celý deň ani história zmien. Zapisuj si, čo si
   zmenil (log má riadok aj pri každom Použiť).

## 3. Štartovacie hodnoty

Tabuľka ukazuje hodnoty autorovho vlastného nastavenia, prečítané z jeho logu z 27.10.2026
(14:09), vedľa predvolených hodnôt AutoISF. Sú to **hodnoty jedného človeka**, nie odporúčanie pre
kohokoľvek iného.

| Nastavenie | Autor | Default AutoISF | Poznámka |
|---|---|---|---|
| autoISF_max | 1,6 | 1,0 (vypnuté) | 1,6 je už silné: ISF môže byť o 60 % silnejší. |
| autoISF_min | 0,6 | 1,0 (vypnuté) | ISF sa pri klesaní môže oslabiť na 60 %. |
| bgAccel_ISF_weight | 0,3 | 0,0 | Reaguje na rýchly rast. 27.10.2026 acce_ISF narazil na strop 1,6. |
| bgBrake_ISF_weight | 0,08 | 0,0 | Brzda pri rýchlom poklese. |
| pp_ISF_weight | 0,09 | 0,0 | Postprandiálny rast. |
| lower_ISFrange_weight | 0,3 | 0,0 | Pod cieľom: slabší ISF. |
| higher_ISFrange_weight | 0,6 | 0,0 | Nad cieľom: silnejší ISF. |
| dura_ISF_weight | 0,03 | 0,0 | Dlhé plató nad cieľom. |
| Blended BG ISF weight | nastav ručne | 0,0 | Len vo forku (kapitola 1). Opatrný štart 0,1–0,2. |
| iob_threshold_percent | 90 % | 100 % | Nad týmto podielom max IOB žiadny SMB. |
| smb_delivery_ratio | 0,5 | 0,5 | |
| smb_delivery_ratio_min | 0,6 | 0,5 | |
| smb_delivery_ratio_max | 0,8 | 0,5 | 0,8 = až 80 % potrebného inzulínu v jednom SMB. |
| smb_delivery_ratio_bg_range | 0,25 | 0,0 | V mmol/l, ak je pod 10. |
| smb_max_range_extension | 5,0 | 1,0 | S párnym cieľom dovolí SMB 5 × 30 min bazálu (asi 1 U pri 0,39 U/h). Toto urobilo SMB 0,95 U 27.10.2026. |
| SMB pri párnom cieli | zapnuté | vypnuté | Spolu s riadkom vyššie. |

Z toho istého logu pre kontext: max IOB 6 U, max bazál 1,9 U/h (≈ 5 × bazál 0,39), autosens max 1,6,
maxSMBBasalMinutes 30, UAM 30, cieľ 6,2 mmol/l, ISF 2,27 mmol/l/U, CR 12 g/U.

## 4. Čo je v pláne

1. Nočné metriky v analýze: minimum BG, priebeh 23:00 → 03:00 → ráno a jasná hranica medzi „zlý bazál
   v profile“ a „treba zmeniť hodnotu AutoISF“.
2. Dávka pri jedle (kapitola 9): keď jej návrhy pár týždňov sedia, vlastný prepínač, ktorým ich
   appka použije sama, s tvrdými stropmi v kóde.
3. Dávka pri jedle: tlačidlo „Eating“ na hlavnej obrazovke a v hodinkách.
4. Kontrola bazálu (kapitola 10): keď jej čísla pár nocí sedia, tlačidlo „Apply“, ktoré zapíše
   vybrané hodiny do profilu.
5. Voliteľné „Vysvetli cez Claude“: appka pošle len zhrnutie a návrh, nikdy surové logy, a model nikdy
   nerozhoduje o dávke.
6. Tep z hodiniek ako druhý signál aktivity (kroky už sú v kapitole 6), ručný režim
   stres / choroba s vlastnými 15 hodnotami.

## 5. Pre vývojárov

- `plugins/aps/.../openAPSAutoISF/BlendedBg.kt` – kapitola 1.
- Kľúče odstránených slotov jedál (`autoISF_slot_*`, `autoISF_meal_window_*`, `autoISF_slots_enabled`,
  `autoISF_weekend_slots_enabled`, `autoISF_holiday_*`) už v kóde nie sú. Hodnoty, ktoré pod nimi
  uložilo staršie zostavenie, ostávajú v preferenciách telefónu a nečítajú sa.
- `logAnalysis/AutoIsfLogParser.kt` – jeden beh na riadok `Result: RT(...)`, nastavenia z riadku
  `OapsProfileAutoIsf(...)`. `AutoIsfLogAnalyzer.kt` – štatistiky, udalosti a tabuľka pravidiel
  z 2.3. `AutoIsfRecentAnalyzer.kt` – čísla posledných hodín. `AutoIsfLogAnalysis.kt` – analýza
  a „Použiť“.
- Unit testy modulu APS bežia vo workflow „AutoISF APK“ s `runTests = true`. Snímka schémy
  preferencií (`app/src/testFull/resources/prefs-schema.txt`) sa udržiava ručne, zoradená.

## 6. Kroky a aktivita

Päť prepínačov v AutoISF settings → **Steps and activity**. Všetky sú vypnuté; vypnuté = ako
upstream. Pravidlá sú prenesené z OpenAPS AIMI (MTR93600/OpenApsAIMI, AGPL-3.0) a **len uberajú**:
nikdy nepridajú SMB ani bazál. Bez údajov o krokoch nič nezasiahne.

| Prepínač | Čo robí |
|---|---|
| Use the phone as step source | Vyberie **jeden** zdroj pre všetky pravidlá krokov, nikdy zmes. **Zapnuté:** len krokomer telefónu. Telefón ukladá kroky do databázy v rovnakej forme ako hodinky (riadky 5/10/15/30/60/180 min, každú minútu), takže funguje aj upstream automatizácia „Steps count“ bez hodiniek. Potrebuje povolenie **Fyzická aktivita** – appka si ho vypýta v hárku povolení. **Vypnuté:** len kroky, ktoré posielajú hodinky. Ak vybraný zdroj nemá čerstvé údaje (mladšie ako 15 minút), pravidlá krokov nerobia nič; ticho sa neprepne na druhý zdroj. Staršia appka v hodinkách posiela 10- a 15-minútovú hodnotu ako samostatné 5-minútové bloky a appka ich sčíta; appka v hodinkách od AAPS #5499 posiela už súčty a appka ich berie tak, ako sú. Appka sama spozná, ktorú formu hodinky posielajú, takže oba zdroje sa čítajú rovnako, aj keď telefón a hodinky nemajú rovnakú verziu. Hodinky počítajú dokončené 5-minútové bloky, preto ich najnovšia hodnota môže byť až 5 minút stará. |
| Sport guard | Tri úrovne podľa krokov (mierna, guard, dlhá). Počas pohybu: temp bazál **0 %**, SMB 0 (mierna: SMB × 0,8). Po zastavení: krátke pridržanie, potom sa SMB a temp bazál pomaly vracajú na 100 % (30 až 120 minút). Hranice krokov pre úrovne sú päť nastavení pod prepínačom (pozri 6.1). |
| Longer SMB interval after activity | Po > 1500 krokoch za 3 h a BG < 120 mg/dl (6,7) aspoň 10 min medzi SMB; kým sa ešte hýbeš (> 100/5 min a > 500/30 min, posledný SMB starší než 20 min) aspoň 15 min. |
| Morning: SMB only after waking | Medzi začiatkom a koncom rannej fázy (default 03:00–10:00) **žiadne SMB, kým sa nenapočíta N krokov za hodinu** (default 150, nastaviteľné). Kým spíš, dawn rise koriguje len temp bazál (ako pri vypnutom SMB). Zobudenie je latch: raz otvorená brána ostane otvorená do konca fázy, aj keď sedíš pri raňajkách. Mimo fázy sa latch resetuje. Bez údajov o krokoch neblokuje nič. Kroky nerozlíšia dawn od jedla – rozlíšia spánok od bdenia; po zobudení rozhoduje tvar rastu (acce_ISF) a deklarácia jedla. |
| Effort protection | Od 25 krokov/min je SMB menšie, pri svižnej chôdzi (40/min a viac) až ×0,45. Po skončení chôdze ochrana doznieva 30 min (krátka prechádzka) až 120 min (30+ min chôdze). Krátky „výbeh“ (len 5-min okno) zmenší SMB teraz, ale nespustí dlhú ochranu – na to treba 15-min okno. |

V logu loopu je riadok `steps: steps (watch) 5m=… 10m=… 30m=… 60m=… 180m=…; …` (`phone`, ak je zdrojom telefón; všetky okná sú súčty) a v dôvode (reason) sú texty
`afterglow …` a `sport guard: …` (pozri 6.1), `effort x0.62: SMB 0.80 -> 0.40U` alebo `Waiting …`.

Bezpečný štart: najprv len zdroj krokov (prepínač **Use the phone as step source**), pozri sa deň-dva na graf krokov a na
riadok `steps:` v logu. Potom **Effort protection** (najmiernejšie, plynulé), potom **Sport guard**.
Upstream automatizácia s triggerom „Steps count“ + akciou „Start temp target“ nahrádza AIMI pravidlo
„cieľ 130 pri aktivite“, preto také pravidlo tu nie je.

Pre vývojárov: `openAPSAutoISF/steps/` – `StepBuckets.kt` (minútové koše, sumy okien),
`PhoneStepCounter.kt` (rozhranie; `AndroidPhoneStepCounter` v androidMain, iOS a desktop vracajú
„nedostupné“), `AutoIsfSteps.kt` (ukladanie do DB, čítanie, pamäť), `StepsActivityRules.kt`,
`EffortActivityBelief.kt` a `WakeGate.kt` (čisté pravidlá, testy v `commonTest`). `determine_basal` dostáva
`steps_activity: StepsActivity`. Kľúče `autoISF_steps_*` v `BooleanKey` a `IntKey`. `AutoIsfSteps.windows` vyberá zdroj (`StepSource`) a číta riadky z hodiniek ako súčty: `watchSendsSums` rozlíši dve formy z hodiniek, `StepWindows.fromWatchBlocks` sčíta bloky staršej appky v hodinkách a `StepWindows.fromWatchSums` prevezme súčty novšej. Sport guard je `ActivityAfterglow.kt`
(čistý, pamäť drží `AutoIsfSteps`); limit temp bazálu beží po výpočte dávky v
`DetermineBasalAutoISF.limitBasalBySteps`.

### 6.1 Sport guard podrobne

Starý guard sa uvoľnil hneď, keď bolo 5 minút 0 krokov, a dávkovanie skočilo späť na 100 %. Teraz
má tri úrovne a pomalý návrat.

Hranice krokov sú nastavenia pod **Sport guard** (čísla nižšie sú predvolené). Každé má povolený rozsah,
takže preklep guard nevypne. Vyššia hranica spustí guard neskôr, teda je menej ochrany. Úrovne sa
kontrolujú od najvyššej; hranica nastavená pod nižšou úrovňou spôsobí len to, že sa nižšia úroveň
preskočí. Rýchly nástup (400 za 5 min a 800 za 10 min) a test „hýbe sa teraz“ (100 krokov za 5 min,
25 krokov/min za 15 min) sú pevné.

| Nastavenie | Predvolené | Rozsah |
|---|---|---|
| Mild: kroky za 60 min | 2500 | 1000 – 5000 |
| Strong: kroky za 30 min | 2000 | 500 – 4000 |
| Strong: kroky za 60 min | 4000 | 1000 – 8000 |
| Long: kroky za 60 min | 6000 | 2000 – 12000 |
| Long: kroky za 180 min | 7000 | 2000 – 20000 |

| Úroveň | Začína pri (sumy krokov) | Počas pohybu | Po zastavení |
|---|---|---|---|
| Mierna | ≥ 2500 krokov za 60 min | bazál 0 %, SMB × 0,8 | bez pridržania; SMB a bazál z 80 % na 100 % za 30 min |
| Guard | ≥ 2000 za 30 min, ≥ 4000 za 60 min, alebo ≥ 400 za 5 min **a** ≥ 800 za 10 min | bazál 0 %, SMB 0 | 10 min pridržanie (bazál 0 %, SMB 0), potom 50 % na 100 % za 60 min |
| Dlhá | ≥ 6000 za 60 min alebo ≥ 7000 za 180 min | bazál 0 %, SMB 0 | 10 min pridržanie, potom 50 % na 100 % za 120 min |

„Bazál 0 %“ je nulový temp bazál. Pri návrate „bazál 50 %“ znamená, že temp bazál nesmie byť nad
50 % bazálu z profilu. Nižší temp ostane, ako je. Limit bazál len zmenšuje.

Príklad, 40-minútová prechádzka (úroveň guard), posledný krok o 12:00:
12:00–12:10 pridržanie, bez bazálu a bez SMB · 12:10 SMB a bazál na 50 % · 12:40 na 75 % · 13:10 späť
na 100 %.

Dobré vedieť:
- **Ako sa vyberie úroveň:** úroveň sa určí v čase pohybu a drží sa v pamäti. Po prechádzke ostanú
  60- a 180-minútové sumy vysoké celé hodiny, preto sa na návrat nepoužívajú. Nová úroveň počas
  jedného návratu môže byť len vyššia.
- **Pohyb alebo nie:** „hýbeš sa teraz“ vyžaduje aspoň 100 krokov za posledných 5 minút **a** reálne
  tempo 25 krokov/min za 15 minút. Platí to rovnako pri novom štarte aj pri chôdzi, ktorá pokračuje
  alebo sa obnoví počas návratu. Nový štart navyše potrebuje úroveň zo súm. Pár krokov doma (kuchyňa,
  WC) pridržanie nikdy nespustí, ani keď sú 60- a 180-minútové sumy ešte vysoké po dávnej prechádzke.
- **Vysoká a stúpajúca glykémia:** nad 10 mmol/l (180 mg/dl) a stúpa → návrat je dvakrát kratší,
  aby sa jedlo neblokovalo hodinu.
- **Nízka alebo klesajúca glykémia:** pod 4,5 mmol/l (81 mg/dl) alebo pokles 5 mg/dl za 5 minút
  a viac → SMB ostáva počas návratu na 0. Bazál ide ďalej podľa rampy.
- **S Effort protection:** platí prísnejší faktor SMB z oboch. Nenásobia sa.
- **Zlé dáta z CGM:** ak beh vzdá (staré dáta, šum, rovná čiara), guard nenastaví nulový temp.
  Loop pri zlých dátach nikdy nezastaví inzulín.
- **Pamäť:** je len v appke. Po reštarte appky nie je žiadny návrat, guard sa spustí znova pri
  ďalšej chôdzi.
- **Bez údajov o krokoch:** guard nerobí nič a dávkovanie je na 100 %, aj v strede chôdze, keď
  senzor v telefóne prestane počítať. Pamäť sa počas medzery zachová.
- **Bez úniku pri vysokej glykémii počas pohybu:** počas pohybu a pridržania ostáva temp bazál na 0 %
  a SMB na 0, aj keď je glykémia vysoká. Pravidlo „vysoká a stúpajúca“ platí až pri návrate. Pri
  dlhej chôdzi alebo behu s vysokým štartom to sleduj.
- Čísla sú v kóde (`ActivityAfterglow.kt`), nie v nastaveniach. Ak bude po pár dňoch logu niektoré
  príliš silné alebo slabé, dáme to upraviť.

V logu (reason loopu):
`afterglow GUARD: moving, basal 0%, SMB 0` · `afterglow GUARD: hold 4/10m, basal 0%, SMB 0` ·
`afterglow GUARD: taper 20/60m, x0.67` (+ `high and rising, half length` alebo `low or falling, SMB 0`) ·
`sport guard: temp basal 1.2 -> 0U/hr` (limit bazálu zmenil temp) · `sport guard: no SMB`.

## 7. SMB vždy s akýmkoľvek senzorom

AAPS povolí **Enable SMB always** a **Enable SMB after carbs** len so senzorom, ktorý si hodnoty sám
vyhladzuje (Dexcom G6 a G7, Libre 2, Libre 3, Syai Tag). Pri inom senzore sú tieto dve voľby vypnuté
a skryté a SMB sa podá len pri aktívnych sacharidoch alebo pri nízkom dočasnom cieli.

Prepínač **SMB always with any sensor** toto obmedzenie zruší. Je v nastaveniach AutoISF, v sekcii
**SMB and sensitivity** (a aj v nastaveniach OpenAPS SMB), nad „Enable SMB always“, a je **predvolene vypnutý**. Nie je to zmena AutoISF, mení
bezpečnostné pravidlo AAPS.

- **Účinkuje hneď:** „Enable SMB always“ a „Enable SMB after carbs“ sú predvolene zapnuté a pri senzore
  mimo zoznamu boli doteraz skryté. SMB vždy je teda aktívne od chvíle, keď prepínač zapneš. Hneď potom
  si obe nastavenia pozri a vypni to, ktoré nechceš.
- **Riziko:** senzor bez vyhladzovania môže ukázať skok, ktorý nie je skutočný. SMB podaný kvôli nemu sa
  nedá vziať späť tak ako dočasný bazál. Môže to skončiť hypoglykémiou.
- **Pred zapnutím:** svoj senzor treba dobre poznať a mať zapnuté vyhladzovanie glykémie (exponenciálne
  alebo priemerovanie, v konfigurácii).
- **V slučke:** kým je prepínač zapnutý a senzor nie je na zozname, v obmedzeniach každého behu je
  `Safety: SMB always and after carbs allowed by the user though the active BG source has no advanced
  filtering`.
- **Jednoduchý režim** používa predvolenú hodnotu, takže tam obmedzenie ostáva.

## 8. Easy tuning (jednoduché ladenie)

AutoISF má 15 čísel. Easy tuning ich nahrádza **dvoma posuvníkmi**, pre ľudí, ktorí sa ich všetky
nechcú učiť. Predvolene je vypnutý a vypnutý znamená presne ako predtým.

**Kde:** nastavenia pluginu OpenAPS AutoISF, úplne hore: prepínač **Easy tuning** a pod ním posuvníky
**Rise** a **Plateau**. **Simple mode** v AAPS skrýva všetky nastavenia AutoISF, preto ho najprv
vypni v nastaveniach AAPS. V Simple mode je Easy tuning vždy vypnutý.

Obrazovka nastavení je krátka, so zapnutým aj vypnutým Easy tuningom: Easy tuning, **Max basal**,
**Max IOB**, **Enable SMB** a jeden riadok pre každú sekciu. Ostatné prepínače a limity SMB, UAM,
autosens a pravidlá cieľa sú v sekcii **SMB and sensitivity**. Nič sa neodstránilo.

| Posuvník | Čo znamená | Vľavo | Vpravo |
|---|---|---|---|
| Rise (vzostup) | ako tvrdo loop zasiahne, keď glykémia stúpa | miernejšie | tvrdšie |
| Plateau (plató) | ako tvrdo loop zasiahne, keď glykémia ostáva vysoko | miernejšie | tvrdšie |

Každý posuvník má deväť polôh, od −4 do +4. Stred (0) je štart.

**Posuvníky na obrazovke AutoISF.** Tie isté dva posuvníky sú aj na obrazovke pluginu (prvá karta
**Easy tuning**), takže na ich posunutie nemusíš ísť do nastavení. Nadpis karty hovorí, kde stoja:
*Easy tuning: Rise +2, Plateau 0*, aj keď je karta zbalená. Poloha sa zapíše, keď pustíš prst,
a loop ju použije pri najbližšom behu. Posuvník ostáva tam, kam si ho dal, kým ním znova nepohneš.
**Both to 0** ich vráti do stredu. S vypnutým Easy tuningom to karta povie a posuvníky nerobia nič.

**Jedno ťuknutie z hlavnej obrazovky.** V konfigurácii QuickLaunch pridaj na lištu plugin
**OpenAPS AutoISF** (skupina *APS*). Ťuknutím na neho sa otvorí obrazovka AutoISF s posuvníkmi hore.

**Keď je Easy tuning zapnutý:**

- Loop berie 15 čísel z tabuľky v kóde (`AutoIsfEasy.kt`) podľa dvoch polôh. Sekcie *AutoISF
  settings* a *SMB delivery settings* sú skryté.
- Do tvojich nastavení sa nič nezapisuje. **Po vypnutí Easy tuningu znova platia hodnoty z plného
  nastavenia, nie z posuvníkov.** Ak si ich nikdy nenastavil, sú to predvolené hodnoty AutoISF
  a s nimi AutoISF nerobí takmer nič.
- Váhy AutoISF sa používajú, aj keď je prepínač *Enable AutoISF weights* vypnutý.
- V logu je riadok napríklad `AutoISF easy tuning: rise +1, plateau 0`.
- Karta analýzy (kapitola 2) navrhuje krok posuvníka, nie hodnotu: „o krok doľava“ alebo „o krok
  doprava“, s tlačidlom **Apply**. *Rise* posúva doľava po poklesoch, ktoré prišli po rýchlom raste,
  *Plateau* doľava po poklesoch alebo doprava po vysokých glykémiách, ktoré vyšli z výšky glykémie.
  Vždy je to jeden krok. Krok môže byť väčší alebo menší než zmena, ktorú by analýza navrhla pre
  samotnú hodnotu, preto si pred použitím pozri tabuľku nižšie.

**Tabuľka.** Posuvník *Rise*:

| Poloha | −4 | −3 | −2 | −1 | 0 | +1 | +2 | +3 | +4 |
|---|---|---|---|---|---|---|---|---|---|
| bgAccel_ISF_weight | 0,05 | 0,08 | 0,10 | 0,12 | 0,15 | 0,19 | 0,22 | 0,26 | 0,40 |
| pp_ISF_weight | 0,010 | 0,015 | 0,020 | 0,025 | 0,030 | 0,035 | 0,040 | 0,050 | 0,060 |
| bgBrake_ISF_weight | 0,12 | 0,12 | 0,11 | 0,11 | 0,10 | 0,10 | 0,09 | 0,09 | 0,08 |

Posuvník *Plateau*:

| Poloha | −4 | −3 | −2 | −1 | 0 | +1 | +2 | +3 | +4 |
|---|---|---|---|---|---|---|---|---|---|
| higher_ISFrange_weight | 0,20 | 0,25 | 0,30 | 0,35 | 0,40 | 0,50 | 0,60 | 0,70 | 0,80 |

*Plateau* mení len váhu výšky glykémie. Začína pôsobiť asi 1,1 mmol/l nad cieľom. Pri glykémii
2,8 mmol/l nad cieľom zosilní ISF o 8 % na polohe −4, o 15 % na polohe 0 a o 30 % na polohe +4.
Krok nad polohou 0 je dvakrát väčší než krok pod ňou. Faktor nikdy neprekročí strop `autoISF_max`
(40 %): poloha +2 naň narazí asi 4,7 mmol/l nad cieľom, poloha +4 asi 3,3 mmol/l nad cieľom.

Pevné, žiadny posuvník ich nemení:

| Nastavenie | Hodnota | Poznámka |
|---|---|---|
| autoISF_max | 1,4 | strop každého faktora |
| autoISF_min | 0,7 | |
| lower_ISFrange_weight | 0,3 | |
| dura_ISF_weight | 0,05 | dĺžka plató; nie je na posuvníku, lebo pri plató skoro vždy rozhoduje výška glykémie |
| Blended BG ISF weight | 0,0 | vypnuté |
| iob_threshold_percent | 80 % | účinkuje len so zapnutým *SMB pri párnom cieli*, ako vždy |
| smb_delivery_ratio_min | 0,5 | na cieli a pod ním |
| smb_delivery_ratio_max | 0,8 | od 0,2 mmol/l nad cieľom |
| smb_delivery_ratio_bg_range | 0,2 mmol/l | |
| smb_max_range_extension | 2 | SMB najviac 2 × 30 min bazálu |

**Prečítaj si pred použitím:**

- Čísla sú opatrný štart. Nikto ich neoveril ako dávkovanie pre teba. Začni na 0 / 0, posúvaj jeden
  posuvník o jednu polohu a sleduj pár dní.
- „Miernejšie“ znamená miernejšiu zmenu ISF. Časť SMB je pevná a je **ostrejšia než bežný AAPS pri
  každej polohe**: až 80 % potrebného inzulínu v jednom SMB (AAPS: 50 %) a SMB veľký až ako
  60 minút bazálu (AAPS: 30 minút).
- Prepínače AutoISF (SMB, UAM, *SMB pri párnom cieli*, pravidlá krokov, ...) ostávajú, ako si ich
  nastavil. Easy tuning mení len tých 15 čísel.

Pre vývojárov: `AutoIsfEasy.kt` (tabuľka), `AutoIsfValues.kt` (jediné miesto, ktoré číta 15 čísel:
tabuľka alebo nastavenia), kľúče `autoISF_easy_mode`, `autoISF_easy_rise`, `autoISF_easy_plateau`,
pravidlo `AutoIsfVisibility.FULL_SETTINGS` v `core/keys`, ktoré skrýva plné nastavenia.

## 9. Dávka pri jedle (Meal dose)

Dávka inzulínu pre každé hlavné jedlo, podaná na začiatku jedla jedným tlačidlom, a návrh tejto dávky
z tvojich doterajších jedál. Predvolene je vypnutá a vypnuté znamená, že nič z tejto kapitoly nebeží.

> **Stav:** nové, vo vetve `meal-dose`; pracovné dni a voľno (9.3) vo vetve `meal-dose-days`.
> Na telefóne s pumpou to ešte nebolo odskúšané.

**Kde:** nastavenia pluginu OpenAPS AutoISF → **Meal dose**: prepínač a po jednej dávke pre obvyklé
raňajky, obed a večeru (0 až 10 U, 0 = bez dávky). So zapnutým prepínačom je na obrazovke pluginu
AutoISF karta **Meal dose**: výber jedla a tlačidlo **Eating**. Ťuknutím na názov karty uvidíš, ako
funguje, a dávku každého jedla s návrhom. Kým je táto časť zbalená, karta napíše, keď je navrhnutá
nová dávka. Simple mode AAPS nastavenia skrýva a dávka pri jedle je v ňom vypnutá.

**Krátka cesta ku karte:** tlačidlá QuickLaunch na hlavnej obrazovke vedia otvoriť obrazovku pluginu.
Otvor **Configure QuickLaunch** (nájde ho vyhľadávanie v appke), zroluj dole k pluginom a pri
**Auto ISF** ťukni na **+**. Uloží sa to hneď. Nové tlačidlo otvorí obrazovku AutoISF a karta
**Meal dose** je na nej úplne hore. Vlastné tlačidlo Eating na hlavnej obrazovke je v pláne, pozri
kapitolu 4.

### 9.1 Tlačidlo Eating

1. Vyber jedlo a veľkosť. Karta označí jedlo podľa hodín (raňajky do 10:30, obed do 15:30, potom
   večera). Veľkosť je **Less** (dávka × 0,7), **Usual** alebo **More** (dávka × 1,3). Keď rozlišuješ
   pracovné dni a voľno, karta ukáže aj typ dňa, pozri 9.3.
2. Ťukni na **Eating**. Okno ukáže dávku a čo sa stane. Pred potvrdením sa nič nepodá.
3. Po potvrdení nastane jedno z dvoch:
    - Glykémia je na cieli alebo nad ním a neklesá: dávka ide hneď do pumpy ako bežný bolus.
    - Inak dávka **čaká**. Kontroluje sa po každom behu loopu a podá sa, len čo to glykémia dovolí,
      najviac 60 minút. Potom sa zahodí. Karta ukazuje čakajúcu dávku a tlačidlo **Cancel the dose**.

| Dávka čaká, keď | Detail |
|---|---|
| chýba čerstvá glykémia | posledná je staršia než 10 minút, alebo chýba profil |
| glykémia je pod cieľom | dočasný cieľ, ak beží, inak cieľ z profilu |
| glykémia klesá | posledná zmena za 5 minút je pod −0,1 mmol/l (−2 mg/dl) |
| pred chvíľou si sa hýbal | pravidlá krokov z kapitoly 6 brzdili loop v posledných 10 minútach |
| pumpa je zaneprázdnená | bolus je vo fronte, alebo sa práve podáva SMB |
| loop nesmie dávať bolus | len pri dávke, ktorá čakala: loop nie je uzavretý, alebo SMB nie sú povolené |

Čo treba vedieť:

- **Kým dávka čaká, loop nedáva SMB.** Vo výstupe AutoISF je riadok
  `meal dose waits for glucose: no SMB`. Dočasné bazály idú ďalej. SMB by sa počítalo bez dávky,
  ktorá má o chvíľu prísť.
- Dávku, ktorá čakala, podá appka bez ďalšej otázky. Loop pri tom musí byť uzavretý a SMB povolené,
  ako pri SMB. Dávka, ktorú potvrdíš práve teraz, je ručný bolus a uzavretý loop nepotrebuje.
- Dávka sa nikdy nepodá dvakrát: z pamäte sa vyberie skôr, než ide do pumpy. Ak ju AAPS alebo pumpa
  odmietne, **neskúša** sa znova. Karta ti to napíše. Dávku, ktorú si práve potvrdil a AAPS ju hneď
  odmietol (napríklad odpojená pumpa), môžeš ťuknúť znova.
- Kontrola, ktorá podá čakajúcu dávku, beží po behu loopu. Otvorenie karty bolus nikdy nespustí.
- Stropy: 10 U v kóde, max bolus z AAPS a limity pumpy.
- Ďalšie jedlo sa dá začať najskôr 90 minút po predošlom.
- Bolus je v ošetreniach s poznámkou typu `Meal dose: Lunch (Usual)`. Sacharidy sa nezadávajú.
- Pri dávke 0 sa jedlo len zaznamená. Zaznamenané jedlá slúžia na prvý návrh, pozri 9.2.
- „Cancel the dose“ zahodí aj jedlo: berie sa ako nezjedené.

### 9.2 Návrh dávky

Ku každému jedlu sa uloží, čo sa dialo **4 hodiny** po stlačení. Z toho appka vypočíta, koľko inzulínu
jedlo **potrebovalo**, teda inzulín, ktorý by glykémiu vrátil tam, kde začala:

```
potreba = inzulín podaný za 4 hodiny (všetky bolusy, plus bazál nad profil, mínus ubratý bazál)
        + IOB na začiatku - IOB na konci
        + (glykémia na konci - glykémia na začiatku) / ISF z profilu
```

Jedlo sa na dávku **použije**, keď platí všetko: veľkosť bola Usual; glykémia neklesla pod
3,9 mmol/l (70 mg/dl); pravidlá krokov loop nebrzdili; do 4 hodín nezačalo ďalšie jedlo; v glykémiách
nie je medzera dlhšia než 30 minút; potreba je medzi 0 a 50 U.

| Prípad | Návrh |
|---|---|
| Glykémia klesla pod 3,9 mmol/l po jednom z posledných 3 jedál s terajšou dávkou a dávka bola podaná | o 20 % menej, hneď |
| Menej než 5 použiteľných jedál | žiadny; karta píše „3 of 5 usual meals for a suggestion“ |
| 5 a viac použiteľných jedál (ráta sa 7 najnovších) | cieľ je podiel zo strednej potreby (medián), ale nikdy viac než najmenšia potreba z týchto jedál. Podiel je najprv 60 %; nárast glykémie ho potom posúva medzi 50 a 80 %, pozri „Nárast posúva podiel“ |
| – dávka je pod cieľom | hore najviac o 10 % na krok, a až po 3 použiteľných jedlách s terajšou dávkou |
| – dávka je nad cieľom | dole najviac o 20 % na krok |
| – dávka nie je nastavená | prvá dávka: polovica cieľa |

Dávky sú v krokoch po 0,05 U. Návrh sa len zobrazí, aj s dôvodom. **Apply** sa ešte raz spýta
a zapíše dávku do nastavení. **Back to …** vráti dávku spred posledného Apply. Jedlá ostávajú len
v telefóne (60 najnovších) a do exportu nastavení sa nezapisujú.

**Prvé jedlá.** Nechaj dávku na 0 a pri každom hlavnom jedle ťukni na **Eating**. Tlačidlo vtedy
jedlo len zaznamená a bolus si dáš sám tak ako vždy. Ten bolus sa ráta: do potreby ide všetok
inzulín za 4 hodiny, teda aj tvoje bolusy a SMB. Ráta sa aj bolus daný krátko pred ťuknutím, cez
IOB na začiatku. Po 4 hodinách pribudne v riadku jedla údaj typu
`Last: 25.11., peak 9.8 mmol/l, lowest 5.1 mmol/l, needed 6.40 U`. Ak je jedlo použiteľné, počítadlo
stúpne, napríklad na „1 of 5 usual meals for a suggestion“. Jedlo vynechané pre pohyb, ďalšie jedlo
alebo chýbajúce dáta má v tom riadku dôvod. Jedlo s veľkosťou Less alebo More, alebo s glykémiou pod
3,9 mmol/l, má bežný riadok a len sa neráta.

Prvý návrh neznamená prvé jedlo. Príde po 5 použiteľných jedlách toho istého druhu (s 9.3 aj toho
istého typu dňa), takže až šieste jedlo môže začať s dávkou z karty.

**Príklad** s vymyslenými číslami. Päť obvyklých večerí potrebovalo 5,5, 6,0, 6,5, 7,0 a 8,0 U.

| Krok | Výsledok |
|---|---|
| Stredná potreba (medián) | 6,5 U |
| Cieľ: 60 % z nej a nie viac než najmenšia potreba (5,5 U) | 3,9 U |
| Prvý návrh, keď dávka nie je nastavená: polovica cieľa | 1,95 U |
| Ďalšie návrhy, každý po 3 použiteľných jedlách s terajšou dávkou | 2,15 U, 2,35 U, 2,60 U … až po 3,9 U |

Od 1,95 U po 3,9 U je to 8 krokov, teda najmenej 24 použiteľných večerí. Cieľ sa po každom jedle
počíta znova, takže sa hýbe s novými jedlami.

**Návrh a dávka sú dve čísla.** Návrh je to, čo karta práve ponúka. Mení sa s novými jedlami
a niekedy nie je žiadny: keď je dávka na cieli, alebo pri kroku hore, kým s terajšou dávkou nie sú
3 použiteľné jedlá. Dávka je číslo v nastaveniach, ktoré tlačidlo podá. Sama sa nezmení nikdy, len
cez **Apply** alebo keď nastavíš novú. Dávku si môžeš kedykoľvek nastaviť sám. Návrhy potom
vychádzajú z tvojho čísla.

**Typický nárast.** Pod posledným jedlom je v riadku údaj typu
`Typical rise: 3.2 mmol/l, peak after 75 minutes (usual meals: 5)`. Nárast je od glykémie pri
ťuknutí po najvyššiu glykémiu za 4 hodiny. Riadok ukazuje strednú hodnotu z tých istých jedál,
z ktorých sa učí dávka (použiteľné, 7 najnovších), a stredný čas po tú najvyššiu glykémiu. Jedlá
uložené buildom spred tejto zmeny čas nemajú, takže riadok môže byť spočiatku bez neho.

**Nárast posúva podiel.** To, ako glykémia stúpa, hovorí viac než samotná potreba: rýchly a skorý
nárast znamená rýchle sacharidy alebo inzulín, ktorý prišiel neskoro, pomalý a neskorý znamená tuky
a bielkoviny a vyšší nárast pri rovnakom jedle a dávke znamená nižšiu citlivosť. Z jednej krivky sa
to od seba oddeliť nedá, preto sa pravidlo pozerá na strednú hodnotu z najmenej 3 použiteľných jedál
**s terajšou dávkou**. To, čo je v jeden deň inak, rieši AutoISF priamo počas jedla.

| Jedlá s terajšou dávkou ukazujú | Podiel, ku ktorému sa dávka vedie |
|---|---|
| Nárast nad 3,0 mmol/l (54 mg/dl), vrchol do 2 hodín a žiadne z najnovších jedál s touto dávkou pod 4,4 mmol/l (80 mg/dl) | o 10 bodov viac, než je dávka teraz: najmenej 70 %, najviac 80 % |
| Nárast pod 1,0 mmol/l (18 mg/dl) | o 10 bodov menej, než je dávka teraz, nie pod 50 %. Dávka na 50 % alebo pod tým ostáva; hore nejde |
| Vrchol neskôr než po 2,5 hodine | pomalé jedlo: dávka hore nejde. Nad 80 % klesá na 80 % |
| Čokoľvek iné, menej než 3 také jedlá, alebo chýba čas vrcholu | pod 60 %: hore smerom k 60 %. Od 60 do 80 %: dávka ostáva. Nad 80 %: dole na 80 % |

Ostatné platí ako doteraz: krok hore je najviac 10 % dávky, krok dole najviac 20 %, dávka nikdy nie
je nad najmenšou potrebou a pokles má prednosť pred všetkým. Karta napíše dôvod aj s číslami,
napríklad „glucose went up by about 4.1 mmol/l, was highest after 55 minutes and stayed above
4.4 mmol/l“. Dávka medzi 60 a 80 % potreby sa už neťahá späť na 60 %, takže podiel, ktorý si nárast
vyslúžil, sa ďalším jedlom nestratí. Prvá dávka (keď nie je nastavená žiadna) sa na nárast nepozerá.
V príklade vyššie by cieľ pokračoval z 3,9 U na 4,55 U (70 %) a 5,2 U (80 %), keby glykémia aj s tými
dávkami stúpala vysoko a skoro.

**Prečítaj si pred použitím:**

- Čísla (60 %, 10 %, 20 %, 4 hodiny, veľkosti 0,7 a 1,3 a hranice pravidla nárastu) sú opatrný prvý
  odhad. Nikto ich neoveril
  ako dávkovanie pre teba.
- Appka nevie, čo ješ. Učí sa tvoje **obvyklé** jedlo. Pri malom jedle zvoľ „Less“ alebo tlačidlo
  nepoužívaj. Ak ťukneš na Eating a potom neješ, máš bolus bez jedla.
- Potreba sa počíta s bazálom a ISF z tvojho profilu. Ak nesedia, nesedí ani potreba.
- Opatrný začiatok: pri prvých jedlách nechaj dávku na 0, pozri „Prvé jedlá“ vyššie.

Pre vývojárov: balík `openAPSAutoISF/mealDose`. `MealDoseRules.kt` (kedy sa dávka smie podať, potreba,
návrh), `MealDoseEngine.kt` (priebeh, za rozhraním `MealDosePorts`), `MealDose.kt` (strana appky),
`MealDoseCodec.kt` (pamäť ako text). Kľúče: `autoISF_meal_dose_enabled`,
`autoISF_meal_dose_breakfast`, `autoISF_meal_dose_lunch`, `autoISF_meal_dose_dinner`; pamäť, ktorá sa
neexportuje: `autoISF_meal_dose_meals`, `autoISF_meal_dose_waiting`, `autoISF_meal_dose_undo`. Do
loopu sa zasahuje na dvoch miestach v `OpenAPSAutoISFPlugin.invoke`: `mealDose.holdsSmb`
a `mealDose.afterRun`. Testy: `MealDoseRulesTest`, `MealDoseCodecTest`, `MealDoseEngineTest`
v `commonTest`. Typický nárast je `MealDoseRules.typicalRise` a `MealRise`; pravidlo podielu je
v `MealDoseRules.learn` (`RiseSignal`, konštanty `SHARE_*`, `RISE_*`, `EARLY_PEAK_MINUTES`,
`LATE_PEAK_MINUTES`). Uložený výsledok môže mať na konci o jedno pole viac, minúty po najvyššiu
glykémiu; build spred tejto zmeny prečíta jedlo bez tohto poľa.

### 9.3 Pracovné dni a voľno

Obed v práci a obed doma často nie sú to isté jedlo. Prepínačom **Work days and days off**
(nastavenia → Meal dose) dostanú obed a večera druhú dávku pre voľné dni a každý typ dňa sa učí
zo svojich jedál. Predvolene je vypnutý.

**Aký je dnes deň?** Deň je pracovný od chvíle, keď prebehne akcia Automatizácie **Work day for the
meal dose**, až do polnoci. Každý iný deň je voľno. Appka od teba preto potrebuje jedno pravidlo
Automatizácie:

1. Otvor **Automation** a ťukni na **+** (Add rule).
2. **Task name:** ľubovoľný názov, napríklad „Work“. **User action** nechaj vypnuté a **Enabled**
   zapnuté. Pravidlo so zapnutým User action beží, len keď ho spustíš ručne.
3. **Add trigger** → **Sensors & connectivity** → **Location**. Daj miestu názov, nastav ho cez
   **Current Location** (keď tam práve si) alebo **Pick from map** a nastav vzdialenosť v metroch.
   Začína na 200 m.
4. Vyber režim **When you are inside the area**. Funguje, aj keď sa príchod nezachytil. Pravidlo
   potom beží znova, kým tam si, najviac raz za 5 minút. Nevadí to: akcia si len zapíše čas.
   „When you enter the area named“ prebehne raz pri príchode a deň sa stratí, keď telefón tú chvíľu
   nezachytí.
5. **Add action** → **Loop & insulin** → **Work day for the meal dose**. Nemá žiadne nastavenia.
6. Ulož ikonou diskety hore.

Ako spúšťač poslúži aj pracovná Wi-Fi (spúšťač **WiFi SSID**) alebo zariadenie Bluetooth (spúšťač
**Connection to Bluetooth device**). Spúšťač Wi-Fi polohu nepoužíva: pozerá na názov siete, ku
ktorej je telefón pripojený.

**Odkiaľ je poloha.** Na obrazovke Automation ťukni vpravo hore na ozubené koliesko →
**Location service**. To isté nastavenie je v zozname všetkých nastavení pod Automation.

| Location service | Čo robí | Hodí sa |
|---|---|---|
| Use passive location (predvolené) | AAPS dostane polohu, len keď si ju vypýta iná appka | pre toto pravidlo nie |
| Use network location | Wi-Fi a vysielače operátora. Funguje v budove. Desiatky metrov s Wi-Fi v okolí, stovky metrov len z vysielačov | práca v budove |
| Use GPS location | Vonku pár metrov. V budove často nie je signál a vtedy ostáva posledné nájdené miesto. Berie viac batérie | práca vonku |

So sieťou alebo GPS si AAPS pýta polohu každých 5 minút. Pravidlo nepozerá na presnosť polohy, len
na vzdialenosť od tvojho miesta. Ak pravidlo v práci neprebehne, zväčši vzdialenosť alebo skús druhý
zdroj. AAPS potrebuje aj povolenie na polohu „vždy“.

Čo treba vedieť:

- **Raňajky sa nedelia.** Majú jednu dávku na každý deň. Raňajky doma sú skôr, než telefón môže
  vedieť, že ideš do práce.
- **Na karte** je pri obede a večeri označené **Work day** alebo **Day off** podľa toho, čo telefón
  zistil. Pred potvrdením môžeš ťuknúť na druhé, napríklad keď telefón dnes nemal polohu. Potvrdzovacie
  okno deň pomenuje. Tvoja voľba platí len pre toto jedno jedlo.
- **Dávky:** „Dose for a usual lunch“ a „Dose for a usual dinner“ sú potom dávky pre pracovné dni.
  Dve nové nastavenia sú dávky pre voľno. Začínajú na 0, takže vo voľný deň sa jedlo len zaznamená,
  kým dávku nenastavíš alebo nepoužiješ prvý návrh.
- **Učenie:** každý typ dňa používa len svoje jedlá. Jedlá spred zapnutia prepínača sa nepoužijú ani
  pre jeden typ. Po vypnutí sa rátajú znova. Voľných dní je málo, takže prvý návrh pre ne príde až
  po niekoľkých týždňoch.
- **Keď sa telefón pomýli:** bez polohy v pracovný deň karta ukáže „Day off“ a vzala by tú dávku.
  Pozri si deň v potvrdzovacom okne.
- **Keď nebeží žiadne pravidlo:** Automation nespúšťa tvoje pravidlá, kým je loop pozastavený alebo
  vypnutý, alebo je pumpa odpojená. Príchod v tom čase sa pri „When you enter the area named“
  stratí. „When you are inside the area“ prebehne, len čo pravidlá zase bežia.
- **Kontrola:** keď pravidlo prebehlo, obrazovka Automation ho má v zázname a karta označí
  **Work day** pri obede a večeri až do polnoci, aj večer doma.
- **Cesta okolo práce vo voľný deň:** pravidlo prebehne aj vtedy, ak je telefón v tej chvíli
  v oblasti. Pred potvrdením ťukni na karte na **Day off**.

Pre vývojárov: `MealDoseRules.day`, `MealDay`, `DoseSlot`. Kľúče: `autoISF_meal_dose_days`,
`autoISF_meal_dose_lunch_off`, `autoISF_meal_dose_dinner_off` a `autoISF_meal_dose_work_day_at`
(čas akcie, neexportuje sa). Akcia je `ActionMealDoseWorkDay` v `plugins/automation`. Uložené jedlá
sú teraz vo verzii 2; verzia 1 z buildu spred tejto zmeny sa stále prečíta.

## 10. Kontrola bazálu (Basal check)

Karta, ktorá prejde posledné dni, nájde hodiny, v ktorých pôsobil len bazál, a pre každú hodinu
profilu ukáže, či jej bazál sedí. Len číta: slučka ju nepoužíva a nemá tlačidlo, ktoré by menilo
profil. Predvolene je vypnutá.

> **Stav:** nové, vo vetve `basal-check`. Prvý build bežal na telefóne a jeho čísla boli priveľké,
> aby sa im dalo veriť: bral aj hodiny, v ktorých slučka korigovala dočasným bazálom. Preto pribudlo
> pravidlo na celé IOB v 10.1. Toto pravidlo ešte nie je potvrdené na telefóne.

**Kde:** nastavenia pluginu OpenAPS AutoISF → **Basal check**: jeden prepínač. So zapnutým
prepínačom je na obrazovke pluginu AutoISF karta **Basal check**, pod kartou analýzy. Na začiatku
je zbalená: otvor ju ťuknutím na názov a kontrolu spusti tlačidlom **Check**; sama nebeží. Simple mode AAPS nastavenie skrýva a karta je v ňom
vypnutá.

### 10.1 Ktoré hodiny sa rátajú

Kontrola prejde celé hodiny (00:00 až 01:00, 01:00 až 02:00, …) posledných 7 dní. Hodina je
**čistá**, a len vtedy sa použije, keď platí všetko z tohto:

| Pravidlo | Hranica |
|---|---|
| žiadny bolus akéhokoľvek druhu (SMB, dávka pri jedle, ručný) v hodine a pred ňou | 3 hodiny |
| žiadne sacharidy a žiadne jedlo spustené tlačidlom Eating v hodine a pred ňou | 4 hodiny |
| IOB z bolusov na začiatku hodiny | najviac štvrtina hodinového bazálu |
| celé IOB na začiatku hodiny, z bolusov aj z dočasného bazálu | najviac polhodina bazálu nad nulou alebo pod ňou |
| žiadna glykémia pod 3,9 mmol/l (70 mg/dl) pred hodinou | 3 hodiny |
| merania glykémie v hodine | aspoň 10, bez medzery dlhšej než 15 minút |
| zmena glykémie v hodine | najviac 2,0 mmol/l (36 mg/dl); viac nie je bazál |
| bazál profilu vtedy, pre túto hodinu a 3 hodiny pred ňou | rovnaký ako teraz |

SMB a ručný bolus sa rátajú rovnako. Po veľkom boluse hranica na IOB čakanie predĺži sama. Pri SMB
cez deň sú čisté hodiny hlavne v noci a veľa denných hodín nedostane žiadny výsledok.

**Aj slučka musí byť v pokoji.** Slučka koriguje dočasným bazálom, aj keď je SMB vypnuté. Hodina,
ktorá začína s veľkým IOB nad nulou, prichádza po vysokom dočasnom bazáli; hodina s veľkým IOB pod
nulou po tom, čo slučka bazál uberala. V oboch prípadoch už slučka riešila niečo iné než bazál,
napríklad jedlo, o ktorom nevedela, a hodina sa nepoužije. Pri bazáli 0,60 U/h je hranica 0,30 U nad
nulou alebo pod ňou.

**Prečo sa hodiny nepoužili.** Pod riadkami karta povie, koľko z prezretých hodín sa nepoužilo,
a vypíše dôvody s počtom hodín pri každom. Hodina sa ráta raz, pri prvom dôvode zo zoznamu, ktorý
pre ňu platí. Vidno z toho, čo kontrole bráni povedať viac: veľa hodín pri „a bolus or an SMB“ je
pri zapnutom SMB bežné; veľa pri „the loop was correcting“ znamená, že noci nie sú na kontrolu
bazálu dosť pokojné.

### 10.2 Čo čistá hodina hovorí

Pre čistú hodinu kontrola spočíta, koľko inzulínu bazálu profilu **chýbalo**:

```
potreba = zmena glykémie v hodine / ISF z profilu
        + inzulín, ktorý slučka dala nad profil v tej hodine
        + IOB na začiatku hodiny - IOB na jej konci
```

Zmena glykémie je sklon priamky cez všetky merania hodiny, takže o nej nerozhodne jedno odľahlé
meranie na kraji. Druhý a tretí riadok sú inzulín, ktorý pôsobil nad rámec profilu; keď slučka bazál
uberala, sú záporné.

Príklad: glykémia za hodinu stúpla o 0,6 mmol/l, ISF je 2,5 mmol/l na U, slučka dala 0,03 U nad
profil a IOB kleslo z 0,10 U na 0,08 U. Potreba je 0,24 + 0,03 + 0,02 = 0,29 U: profilu v tej hodine
chýbalo 0,29 U.

**Bazál pôsobí s oneskorením.** Z bazálu podaného v jednej hodine pôsobí asi 8 % v tej istej hodine,
31 % v nasledujúcej, 29 % a 19 % v ďalších dvoch (inzulín s vrcholom po 75 minútach a 6 hodinami
účinku). Preto potreba čistej hodiny patrí **trom hodinám pred ňou**. Hodina profilu dostane za
každú noc priemer potrieb troch hodín po nej a aspoň dve z tých troch musia byť čisté. Autotune
v AAPS dáva potrebu na tri predchádzajúce hodiny rovnako.

### 10.3 Návrh

Pre každú hodinu profilu sa berú **dve najnovšie noci** s výsledkom, žiadna staršia než 7 dní. Karta
ukáže obe aj s dátumom.

| Dve noci | Karta povie |
|---|---|
| obe potrebovali viac, o vyše 5 % bazálu | zvýšiť o polovicu menšej potreby, najviac o 10 % |
| obe potrebovali menej, o vyše 5 % bazálu | znížiť o polovicu menšej potreby, najviac o 20 % |
| obe do 5 % bazálu | „The basal of this hour fits.“ |
| neukazujú rovnakým smerom | „The two nights do not agree.“ Bez návrhu. |
| je len jedna noc | zatiaľ bez návrhu |

**Hypo má prednosť.** Glykémia pod 3,9 mmol/l v hodine bez bolusu 3 hodiny, bez jedla 4 hodiny
a takmer bez IOB z bolusov je hypo na samotnom bazáli. IOB pod nulou hypo nevylučuje, IOB nad nulou
väčšie než polhodina bazálu áno. Tri dni potom dostávajú tri hodiny pred ňou
návrh „o 10 % menej“ a stačí na to jedna noc. 3 hodiny po hypo sa nepoužijú nikdy: cesta späť hore
nie je bazál.

**Po zmene profilu** ukazujú hodiny za zmenou starý bazál a vynechajú sa. Nový návrh pre ne potrebuje
dve nové noci, takže medzi dvoma krokmi sú vždy dve noci.

Karta vypíše len hodiny, ktoré majú za sebou noc alebo hypo, a povie, koľko hodín nevypísala.

**Ak chceš návrh použiť,** hodnotu si do profilu prepíš sám: **Profile** → **Edit** → záložka
**BAS** → zmeniť bazál danej hodiny → **Save** → **Activate**. Nový bazál platí až po **Activate**.
Ak chceš cestu späť, profil si najprv skopíruj cez **Clone**. Susedné hodiny dostávajú návrh väčšinou
spolu, lebo vychádzajú z tých istých čistých hodín: zmeň ich naraz. Karta potom tieto hodiny
a hodiny okolo nich vynechá, kým nebudú dve nové noci.

### 10.4 Čo nevie

- **ISF.** Veľkosť potreby vychádza z ISF v profile. So zlým ISF je smer stále správny, veľkosť nie.
  Aj preto „polovica“ a stropy 10 % a 20 %.
- **Pohyb.** Na kroky sa nepozerá. Prechádzka v čistej hodine vyzerá ako priveľa bazálu.
- **Jedlo, o ktorom appka nevie.** Bez sacharidov, bez bolusu a bez tlačidla Eating kontrola jedlo
  nevidí. Neskorý snack s vypnutým SMB vyzerá ako primálo bazálu.
- **Senzor.** Hypo z preležania senzora vyzerá ako skutočné hypo a prvý deň senzora môže byť mimo.
- **Nezvyčajné dni.** Choroba, alkohol alebo šport deň predtým menia, čo telo potrebuje. Dve noci
  sú málo: pred zmenou profilu si pozri dátumy na karte aj samotné noci.
- **Profil s percentom alebo posunom.** Hodiny z takého času majú iný bazál než teraz a vynechajú
  sa. Kým taký profil beží teraz, vynechajú sa staršie hodiny.
- **Bloky bazálu, ktoré začínajú vnútri hodiny.** Kontrola berie bazál na začiatku každej hodiny.

Čísla (3 a 4 hodiny, štvrtina, polhodina bazálu, 5 %, polovica, 10 %, 20 %, dve noci, 7 dní) sú
opatrný prvý odhad, nie overené dávkovanie.

Pre vývojárov: balík `openAPSAutoISF/basalCheck` – `BasalCheckRules` (každé pravidlo a číslo),
`BasalCheckEngine` (prechod hodinami), `BasalCheck` (strana appky), `BasalCheckViewModel`
a `BasalCheckCard`. `InsulinHistory` drží dva súčty z histórie, ktoré majú dávka pri jedle
a kontrola bazálu spoločné. Kľúč: `autoISF_basal_check_enabled`. Testy: `BasalCheckRulesTest`,
`BasalCheckEngineTest`.

## 11. Učenie (Learning)

Slučka sa z posledných 8 týždňov učí, čo potrebovali chvíle podobné tej terajšej, a používa to na
dvoch miestach. Každé má vlastný prepínač a oba sú predvolene vypnuté:

- **Pri vzostupe glykémie** robí SMB silnejšie alebo slabšie.
- **V pokojnom čase** znižuje bazál. Nikdy ho nezvyšuje.

„Podobná chvíľa“ je rovnaký čas dňa, rovnaký typ dňa (pracovný deň alebo voľno) a podobné kroky
a tep. Jedlo netreba zadávať: vzostup sa číta z krivky glykémie.

Toto je jediná časť forku, ktorá mení dávkovanie sama. Nemení žiadne nastavenie ani profil. Max
IOB, max minúty SMB, max bazál a hranice AutoISF platia nad tým ako doteraz.

> **Stav:** nové, vo vetve `learning`. Na telefóne nainštalované 5. 12. 2026: nastavenia a karta sa
> zobrazujú a história sa prečíta. Dávkovanie v behu slučky zatiaľ nezmenilo. Pravidlá sú overené
> unit testami na vymyslených krivkách glykémie. Jedno pravidlo sa zmenilo po prvom pohľade na
> skutočné dáta: aj slabšie SMB teraz čakajú na kontrolu na minulosti (kapitola 11.4).

**Kde:** nastavenia pluginu OpenAPS AutoISF → **Learning**:

| Nastavenie | Čo robí |
|---|---|
| Learning adjusts SMB | časť pre SMB, kapitola 11.2 |
| Learning: strongest SMB | strop pre silnejšie SMB v percentách, 100 až 120, predvolene 110. Pri 100 sa SMB len zoslabujú |
| Learning lowers basal | časť pre bazál, kapitola 11.3 |

Keď je zapnutý aspoň jeden prepínač, obrazovka pluginu AutoISF ukáže kartu **Learning** pod kartou
analýzy. Začína zbalená: otvoríš ju ťuknutím na názov. Karta len ukazuje. AAPS Simple mode
nastavenia skrýva a v Simple mode je učenie vypnuté.

**Prvýkrát** appka prečíta 56 dní histórie. Chvíľu to trvá a beží to na pozadí; karta ukazuje, ako
ďaleko je. Potom raz za hodinu dočíta novú hodinu.

### 11.1 Podobné chvíle

O každej chvíli učenie vie toto:

| Čo | Ako sa to číta |
|---|---|
| čas dňa | hodiny telefónu |
| pracovný deň alebo voľno | sobota a nedeľa sú voľno, ostatné dni pracovné. Ak používaš akciu Automatizácie „Work day for the meal dose“ (kapitola 9.3), deň s akciou je pracovný aj cez víkend a všedný deň bez nej do 11:00 je voľno: sviatok alebo deň doma |
| kroky za posledné 3 hodiny | uložené počty krokov, z hodiniek alebo z telefónu |
| kroky za posledných 24 hodín | to isté. Pohyb zlepšuje účinok inzulínu asi na deň, takže noc po dlhej prechádzke nie je ako noc po dni pri stole |
| námaha bez krokov | minúty z posledných 3 hodín s tepom aspoň 1,5-násobku obvyklého pokojového a s menej než 150 krokmi za 5 minút: bicykel, posilňovanie alebo stres |
| pokojový tep | tep poslednej noci (00:00 až 06:00, hodnota, nad ktorou je 9 z 10 meraní) mínus obvyklý (prostredný zo 14 nocí predtým). Vyšší než obvykle môže znamenať chorobu alebo zlú noc |

Hodnota, ktorá nie je známa, sa vynechá. Bez hodiniek učenie pracuje s časom a typom dňa.

Dve chvíle sa porovnávajú hodnotu po hodnote. Každá hodnota dá číslo medzi 0 a 1 a čísla sa
násobia:

| Hodnota | Polovičnú váhu má pri rozdiele asi |
|---|---|
| čas dňa | 1,8 hodiny pri vzostupoch, 2,4 hodiny pri pokojných hodinách |
| typ dňa | druhý typ má váhu 0,4 |
| kroky za 3 hodiny | 500 oproti 2100 alebo 3000 oproti 6100 (porovnávajú sa odmocniny) |
| kroky za 24 hodín | 4000 oproti 8600 alebo 10000 oproti 16700 |
| námaha bez krokov | 24 minút |
| pokojový tep | 6 úderov za minútu |
| ako rýchlo sa vzostup začal | 9 mg/dl za 15 minút (0,5 mmol/l) |

Od 0,3 je chvíľa z minulosti „podobná“. Novšia chvíľa váži viac: 21 dní stará má polovičnú váhu.
Nič staršie než 56 dní sa nepoužije.

Odpoveď pre terajšiu chvíľu je vážený priemer toho, čo bolo správne pre chvíle z minulosti. Nič sa
nefituje a nie je tu žiadna neurónová sieť.

### 11.2 SMB pri vzostupe

**Vzostup** je glykémia, ktorá za 15 minút stúpne o 0,5 mmol/l (9 mg/dl) alebo viac a ani raz
neklesne. 90 minút po hypo (pod 3,9 mmol/l) je stúpajúca glykémia cesta späť, nie vzostup. Nový
vzostup sa začína najskôr 2 hodiny po predošlom; skoršie stúpanie patrí k tomu istému vzostupu.

**Ako vzostup skončil**, sa hodnotí 4 hodiny po jeho začiatku, alebo keď sa začne ďalší:

| Čo sa stalo po vrchole | Hovorí to: správny faktor bol | Váha |
|---|---|---|
| glykémia pod 3,9 mmol/l (70 mg/dl) | 80 % faktora, ktorý pôsobil | 3× |
| glykémia pod 4,4 mmol/l (80 mg/dl) | 90 % | 2× |
| nič z ostatného | 100 % | 1× |
| viac než 60 minút nad 10 mmol/l (180 mg/dl), ale dobrý koniec | 105 % | 1× |
| glykémia skončí viac než 1,7 mmol/l (30 mg/dl) nad cieľom, aj po započítaní zostávajúceho IOB | 110 % | 1× |

Hypo uberie viac, než vysoká glykémia pridá, a ráta sa trikrát. To, čo vzostupy hovoria, preto
klesá rýchlo a rastie pomaly.

„Faktor, ktorý pôsobil“ je dôležitý: vzostup, pri ktorom učenie už dalo 108 % a ktorý skončil
dobre, hovorí „108 % bolo správne“, nie „100 % bolo správne“. Bez toho by sa učenie učilo
z vlastnej práce a točilo by sa v kruhu.

**Faktor pre terajší vzostup** je vážený priemer z podobných vzostupov, medzi 80 % a tvojím
stropom. Zmena menšia než 2 % sa nerobí.

| Aby boli SMB | Treba |
|---|---|
| slabšie | 4 podobné vzostupy **a** časť týždňa otvorenú pre slabšie SMB |
| silnejšie | 8 podobných vzostupov, z nich 5 s terajšími nastaveniami AutoISF, **a** časť týždňa otvorenú pre silnejšie SMB |

**Časť týždňa** je jeden typ dňa a štyri hodiny dňa, napríklad „Work day, 12:00 to 16:00“. Pre
silnejšie SMB a pre slabšie SMB sa otvára každá zvlášť.

Pre **slabšie** SMB je otvorená, keď kontrola na minulosti (kapitola 11.4) dopadla dobre za všetky
časti a v tejto časti boli odhady pre slabšie SMB bližšie než „bez zmeny“. Netreba na to vzostupy
s terajšími nastaveniami AutoISF a hypo ju nezatvorí.

Pre **silnejšie** SMB je otvorená, keď platí všetko z tohto:

| Pravidlo | Hranica |
|---|---|
| vzostupy v tejto časti za posledných 56 dní | 12 alebo viac |
| z nich vzostupy s terajšími nastaveniami AutoISF | 6 alebo viac |
| kontrola na minulosti (kapitola 11.4) | za všetky časti bol model bližšie než „bez zmeny“ častejšie než ďalej a v tejto časti boli bližšie aj jeho odhady pre silnejšie SMB |
| žiadne hypo po vzostupe v tejto časti | za posledných 7 dní |

**Terajšie nastavenia AutoISF.** Vzostup so slabšími nastaveniami nič nehovorí o faktore navyše
k silnejším. Preto sa pri každom vzostupe uloží jedno číslo za nastavenia jeho času: 15 čísel
AutoISF (z nastavení alebo z Easy tuningu), prepínač váh AutoISF, max IOB a oboje max minúty SMB.
Keď niektoré z nich zmeníš, SMB sa nezosilňujú, kým nie je dosť vzostupov s novými nastaveniami:
asi týždeň pri jedle, ktoré ješ každý deň. Vzostupy z času pred zapnutím učenia také číslo nemajú.
Môžu SMB zoslabiť, ale nikdy zosilniť.

**Kde faktor pôsobí.** Na ISF, ktoré AutoISF vypočítal pre daný beh slučky, rovnako ako vlastné
faktory AutoISF: 110 % spraví ISF o 10 % menšie. ISF nikdy neopustí autoISF_min a autoISF_max; kde
je AutoISF už na hranici, nič sa nepridá. Faktor pôsobí, kým vzostup trvá: najviac 2 hodiny a kým
glykémia nie je viac než 1 mmol/l (18 mg/dl) pod najvyššou hodnotou vzostupu.

Je určený pre SMB. V behu slučky, ktorý SMB dať nemôže, ostáva ISF, ako je: SMB sú vypnuté, cieľ je
nepárny (pri „SMB on even targets“), IOB je nad svojím limitom alebo je zatvorená ranná brána
(wake gate).

**Čo znamená 110 %.** Je to ISF celého behu slučky, nie veľkosť jedného SMB. S týmto ISF sa preto
rátajú aj predikcie daného behu a dočasný bazál, ktorý beh nastaví, tak ako pri každom faktore
AutoISF. Za celý vzostup je 110 % asi o 10 % viac inzulínu. Jeden SMB sa môže zmeniť aj o viac,
lebo ISF určuje aj to, o koľko má glykémiu ešte znížiť inzulín, ktorý už pôsobí (IOB). Max IOB,
max minúty SMB a max bazál obmedzujú každý beh ako doteraz.

**Dočasné ciele a pravidlá krokov.** Kým beží dočasný cieľ alebo kým slučku brzdí „Sport guard“
či „Effort protection“ z kapitoly 6, faktor je 100 %. Vzostup, v ktorom taký čas nastal počas
4 hodín, keď sa sleduje, sa nepoužije na učenie: to, ako skončil, o faktore nič nehovorí. Pri
vzostupe, ktorý slučka nevidela, sa dočasný cieľ prečíta z histórie. „Longer SMB interval after
activity“ a „Morning: SMB only after waking“ sa sem nerátajú: sú zapnuté príliš často a učenie by
sa nemalo z čoho učiť.

### 11.3 Bazál v pokojnom čase

**Pokojná hodina** je celá hodina z minulosti, pre ktorú platí všetko z tohto:

| Pravidlo | Hranica |
|---|---|
| žiadny rýchly vzostup glykémie (ako v 11.2) v hodine a pred ňou | 3 hodiny |
| žiadne sacharidy a žiadne jedlo cez tlačidlo Eating v hodine a pred ňou | 4 hodiny |
| žiadna glykémia pod 3,9 mmol/l (70 mg/dl) pred hodinou | 3 hodiny |
| merania glykémie v hodine | 10 alebo viac, bez medzery dlhšej než 15 minút |
| zmena glykémie za hodinu | najviac 2,0 mmol/l (36 mg/dl) |
| IOB na začiatku hodiny | najviac 2 hodiny bazálu, nad nulou alebo pod ňou |

Je to širšie než kontrola bazálu z kapitoly 10: SMB pred hodinou je povolené, lebo inzulín, ktorý
ešte pôsobí, sa započíta. Čím viac IOB, tým menej však hodina váži: pri IOB vo výške jednej hodiny
bazálu má polovičnú váhu.

Pre pokojnú hodinu sa potreba vyráta ako v kapitole 10.2. Potom sa zapíše ako časť bazálu
z profilu: potreba o 0,2 U menšia pri bazáli 0,8 U/h je 75 %. Žiadna hodina nepovie menej než 50 %
ani viac než 150 %.

Hodina s hypom a takmer bez IOB (najviac pol hodiny bazálu) hovorí 75 % a ráta sa dvakrát.

**Odpoveď pre terajší pokojný čas** je vážený priemer z podobných pokojných hodín.

| Hodiny hovoria | Čo sa stane |
|---|---|
| menej než 98 % | bazál sa zníži na túto hodnotu, najnižšie na 80 % |
| 98 % až 102 % | nič |
| viac než 102 % | nič. Karta číslo ukáže. Bazál sa odtiaľto nikdy nezvyšuje: pozri kontrolu bazálu (Basal check) |

Bazál sa zníži, len keď platí všetko z tohto:

| Pravidlo | Hranica |
|---|---|
| teraz je pokojný čas | žiadny rýchly vzostup glykémie za posledné 3 hodiny |
| podobné pokojné hodiny | 8 alebo viac |
| časť týždňa je otvorená | 20 alebo viac pokojných hodín v nej a kontrola na minulosti (11.4) dopadla dobre |
| nebeží dočasný cieľ a pravidlá krokov slučku nebrzdia | |
| autosens nevidí rezistenciu | jeho pomer je 1,0 alebo menej |
| terajšia glykémia | najviac 1,5 mmol/l (27 mg/dl) nad cieľom |

**Ako.** Beh slučky dostane pomer citlivosti rovnakou cestou, akou ho dáva autosens: bazál a ISF
sa hýbu spolu. Pri zapnutom autosens sa použije nižší z oboch pomerov, nikdy ich súčin, lebo oba
čítajú z glykémie to isté. V logu behu slučky je potom „Autosens ratio: 0.9“ a „Adjusting basal
from … to …“.

Ak je v AAPS zapnuté „Sensitivity raises target“ (predvolene je), zdvihne sa aj cieľ daného behu,
rovnako ako pri autosens: pri 80 % sa z cieľa 5,5 mmol/l (100 mg/dl) stane 6,1 mmol/l (110 mg/dl).

### 11.4 Kontrola na minulosti

Skôr než model smie zmeniť SMB alebo znížiť bazál, musí na tvojej vlastnej minulosti ukázať, že je
lepší než nerobiť nič.

Každý vzostup a každá pokojná hodina z posledných 28 dní sa odhadne zo vzoriek **spred svojho
dňa**, nikdy z neskorších. Odhad sa potom porovná s tým, čo bolo správne:

- **bližšie** než „bez zmeny“ (100 %): bod pre model,
- **ďalej**: bod proti nemu.

Karta ukazuje obe čísla, za všetky časti týždňa spolu aj za každú zvlášť. Časť týždňa je otvorená,
len keď platí oboje:

- za všetky časti má model viac bodov pre než proti,
- v danej časti boli jeho odhady pre to, čo sa má otvoriť (silnejšie SMB, slabšie SMB alebo menej
  bazálu), bližšie než „bez zmeny“.

Časť, v ktorej to model nikdy nenavrhol, tam nič neukázal, preto ostáva zatvorená. To, že mal
pravdu pri slabších SMB, časť pre silnejšie SMB neotvorí, a naopak.

Na túto kontrolu čakajú aj slabšie SMB. Hypo po vzostupe je často náhoda: na prvých skutočných
dátach boli odhady pre slabšie SMB ďalej než „bez zmeny“ pri 8 z 9 vzostupov. Občasné hypo preto
SMB nezoslabí. Hypo však ďalej na 7 dní zatvára svoju časť týždňa pre silnejšie SMB.

### 11.5 Karta

| Riadok | Čo hovorí |
|---|---|
| Model of 12:40: 172 rises and 880 quiet hours. | kedy bol model naposledy postavený a z čoho |
| Now: … | čo učenie spravilo v poslednom behu slučky, a prečo nič, ak nespravilo nič |
| Check on the last 28 days: … | kontrola z 11.4 za všetky časti týždňa |
| Work day, 12:00 to 16:00 … 108 % | jedna časť týždňa: čo jej vzorky hovoria v priemere, koľko ich je, kontrola v tejto časti a či je otvorená, alebo na čo čaká. Časť vzostupov má jeden riadok pre silnejšie SMB a jeden pre slabšie SMB |

V logu slučky je pre každý beh jeden riadok, ktorý sa začína `learning:`, vedľa riadku `steps:`
z kapitoly 6, napríklad `learning: rise, SMB x1.08 (14 rises like this); ISF 42.0 -> 38.9`.

### 11.6 Čo nevie

- **Veľkosť jedla.** Malý a veľký obed vyzerajú rovnako, kým rozdiel neukáže glykémia. Trochu
  pomáha, ako rýchlo sa vzostup začne. Viac pomáha tlačidlo Eating, ak sa používa: vzostupy s inou
  veľkosťou jedla majú polovičnú váhu.
- **Prečo glykémia stúpa.** Jedlo, stres aj upchatá kanyla sú všetko „vzostup“.
- **Jedlá v nezvyčajnom čase.** Učenie vie, čo potrebuje tvoj utorkový obed, lebo ich bolo veľa.
  Pre koláč o 15:00 je podobných chvíľ málo a nič sa nezmení.
- **Typ dňa skôr, než akcia prebehla.** Ráno vo sviatok, pred 11:00, sa všedný deň ešte ráta ako
  pracovný.
- **Senzor.** Hypo z preležania senzora vyzerá ako skutočné hypo. Pri SMB to učenie len spraví
  opatrnejším; pri bazáli ho môže v také noci o pár percent znížiť.
- **Dni, ktoré nie sú ako ostatné.** O chorobe ani výmene kanyly nevie. Kontrola na minulosti
  hovorí len to, že model mal pravdu častejšie než nie.
- **Tvoje nastavenia.** Ak nastavenia AutoISF meníš často, časť pre SMB väčšinou čaká.
- **Hypá z nastavení, ktoré si už zmenil.** Keď si AutoISF pre hypá zoslabil, učenie si tie hypá
  ešte pár týždňov pamätá a môže SMB zoslabiť viac, než treba. Vzostupy s inými nastaveniami majú
  váhu 0,3 a každá vzorka má po 21 dňoch polovičnú váhu.

Čísla tejto kapitoly (0,5 mmol/l, 4 hodiny, 80 % až 110 %, 4 a 8 vzostupov, 12 a 6, 7 dní,
20 hodín, šírky, 21 a 56 dní) sú opatrný prvý odhad, nie overené dávkovanie.

Pre vývojárov: balík `openAPSAutoISF/learning` – `LearningRules` (každé pravidlo a číslo),
`ActivitySignals` (kroky a tep), `LearningEngine` (čítanie histórie, beh slučky, model),
`LearningCodec` (úložisko), `Learning` (strana appky), `LearningViewModel` a `LearningCard`.
V `OpenAPSAutoISFPlugin.invoke` sa učenie pýta pred `autoISF()` (`learning.before`), faktor SMB ide
na `variable_sens` po `loop_smb` (`learning.sens`) a časť pre bazál vstupuje ako kópia výsledku
autosens. Kľúče: `autoISF_learning_smb`, `autoISF_learning_smb_max`, `autoISF_learning_basal`
a úložisko `autoISF_learning_samples` a `autoISF_learning_progress` (neexportuje sa). Testy:
`LearningRulesTest`, `ActivitySignalsTest`, `LearningCodecTest`, `LearningEngineTest`.
