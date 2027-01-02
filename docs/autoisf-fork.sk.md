# AutoISF fork: blended BG, ladiaca karta a Easy tuning

Cadence, zostavenie AndroidAPS (github.com/Romcoloop/Cadence), mení plugin **OpenAPS AutoISF** na šiestich
miestach a lištu QuickLaunch na jednom (kapitola 8.1). Všetko ostatné je upstream AndroidAPS.

**Nová inštalácia?** Auto ISF nebeží, kým nespravíš tri kroky z časti
[Prvé spustenie](#prvé-spustenie).

| Čo | Kde v appke | Vypnuté znamená |
|---|---|---|
| 1. Blended BG pre bg_ISF | AutoISF settings → Blended BG ISF weight | váha 0,0 = ako upstream |
| 2. AutoISF log analysis (ladiaca karta) | karta na obrazovke pluginu AutoISF | len číta; zapisuje po „Použiť“ |
| 3. Kroky a aktivita | AutoISF settings → Steps and activity | všetky prepínače vypnuté = ako upstream |
| 4. SMB vždy s akýmkoľvek senzorom | AutoISF settings → SMB always with any sensor | prepínač vypnutý = ako upstream |
| 5. Easy tuning: dva posuvníky namiesto 15 čísel | nastavenia pluginu AutoISF → Easy tuning | prepínač vypnutý = platí plné nastavenie |
| 6. Meal buttons: bolus z okna Insulin alebo z tlačidla QuickWizard nastaví na čas aj dva posuvníky | karta na obrazovke pluginu AutoISF | žiadny riadok zapnutý = ako predtým |

Všetko je vo vetve `main`. **Inštaluj buildy z `main`.**
Build: GitHub Actions workflow „AutoISF APK“ (APK pre telefón aj hodinky; `runTests = true` najprv
spustí unit testy modulu APS).

> **Pred inštaláciou nového APK:** Maintenance → Export settings.
> Nič tu nemení nastavenie ani profil samo. Každú hodnotu nastavuješ ty: v nastaveniach alebo
> tlačidlom „Použiť“ v karte analýzy po potvrdení. Je jedna výnimka a tá sama dávkovanie nemení:
> telefónu, ktorý pravidlá krokov už používal, appka uloží, ktorá forma nastavenia krokov platí,
> a zapne **Activity protection** pre deň, keď si vyberieš krátku formu (kapitola 6).
> Ani meal button (kapitola 8.1) nezapisuje žiadne nastavenie. Na nastavený čas po jeho použití
> loop berie dve polohy, ktoré si tomu tlačidlu dal ty.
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
2. Voliteľné „Vysvetli cez Claude“: appka pošle len zhrnutie a návrh, nikdy surové logy, a model nikdy
   nerozhoduje o dávke.
3. Tep z hodiniek ako druhý signál aktivity (kroky už sú v kapitole 6), ručný režim
   stres / choroba s vlastnými 15 hodnotami.

## 5. Pre vývojárov

- `plugins/aps/.../openAPSAutoISF/BlendedBg.kt` – kapitola 1.
- Kľúče odstránených slotov jedál (`autoISF_slot_*`, `autoISF_meal_window_*`, `autoISF_slots_enabled`,
  `autoISF_weekend_slots_enabled`, `autoISF_holiday_*`) už v kóde nie sú. Hodnoty, ktoré pod nimi
  uložilo staršie zostavenie, ostávajú v preferenciách telefónu a nečítajú sa.
- Kontrola bazálu (Basal check) a učenie (Learning) zo starších zostavení sú odstránené aj so svojimi
  kľúčmi (`autoISF_basal_check_enabled`, `autoISF_learning_*`). Čo uložili, ostáva v preferenciách
  telefónu tiež a nečíta sa ani neexportuje.
- Dávka pri jedle (Meal dose, tlačidlo „Eating“) zo starších zostavení je odstránená tiež, aj so
  svojimi kľúčmi (`autoISF_meal_dose_*`) a s akciou Automatizácie „Work day for the meal dose“. Čo
  uložila, ostáva v preferenciách telefónu a nečíta sa ani neexportuje, a dávka, ktorá čakala, sa
  nepodá. Pravidlo automatizácie, ktoré tú akciu malo, sa načíta ďalej, len bez nej.
- `logAnalysis/AutoIsfLogParser.kt` – jeden beh na riadok `Result: RT(...)`, nastavenia z riadku
  `OapsProfileAutoIsf(...)`. `AutoIsfLogAnalyzer.kt` – štatistiky, udalosti a tabuľka pravidiel
  z 2.3. `AutoIsfRecentAnalyzer.kt` – čísla posledných hodín. `AutoIsfLogAnalysis.kt` – analýza
  a „Použiť“.
- Unit testy modulu APS bežia vo workflow „AutoISF APK“ s `runTests = true`. Snímka schémy
  preferencií (`app/src/testFull/resources/prefs-schema.txt`) sa udržiava ručne, zoradená.

## 6. Kroky a aktivita

AutoISF settings → **Steps and activity**. Na začiatku je všetko vypnuté; vypnuté = ako
upstream. Pravidlá sú prenesené z OpenAPS AIMI (MTR93600/OpenApsAIMI, AGPL-3.0) a **len uberajú**:
nikdy nepridajú SMB ani bazál. Bez údajov o krokoch nič nezasiahne.

Obrazovka má dve formy. Vyberá ich posledný prepínač **Set each step rule by hand**:

- **Krátka forma** (prepínač je vypnutý; tu začína nová inštalácia). Jeden prepínač **Activity
  protection** zapne tri pravidlá naraz. Jedna voľba **Sensitivity to steps** nastaví hranice krokov
  pre Sport guard.
- **Ručne** (prepínač je zapnutý). Každé z troch pravidiel má vlastný prepínač a Sport guard má
  svojich päť hraníc krokov. Takto vyzerala obrazovka vo všetkých zostaveniach pred krátkou formou.

Zdroj krokov a ranná brána sú v oboch formách rovnaké.

| Riadok | Forma | Čo robí |
|---|---|---|
| Use the phone as step source | obe | Vyberie **jeden** zdroj pre všetky pravidlá krokov, nikdy zmes. **Zapnuté:** len krokomer telefónu. Telefón ukladá kroky do databázy v rovnakej forme ako hodinky (riadky 5/10/15/30/60/180 min, každú minútu), takže funguje aj upstream automatizácia „Steps count“ bez hodiniek. Potrebuje povolenie **Fyzická aktivita** – appka si ho vypýta v hárku povolení. **Vypnuté:** len kroky, ktoré posielajú hodinky. Ak vybraný zdroj nemá čerstvé údaje (mladšie ako 15 minút), pravidlá krokov nerobia nič; ticho sa neprepne na druhý zdroj. Staršia appka v hodinkách posiela 10- a 15-minútovú hodnotu ako samostatné 5-minútové bloky a appka ich sčíta; appka v hodinkách od AAPS #5499 posiela už súčty a appka ich berie tak, ako sú. Appka sama spozná, ktorú formu hodinky posielajú, takže oba zdroje sa čítajú rovnako, aj keď telefón a hodinky nemajú rovnakú verziu. Hodinky počítajú dokončené 5-minútové bloky, preto ich najnovšia hodnota môže byť až 5 minút stará. |
| Activity protection | krátka | Sport guard, dlhší interval SMB po aktivite a Effort protection – všetky tri naraz zapnuté alebo vypnuté. Čo robí každé z nich, je v troch riadkoch „ručne“ nižšie. |
| Sensitivity to steps | krátka | Vidno ju, kým je Activity protection zapnutá. Low, Medium alebo High: jedna voľba namiesto piatich hraníc krokov pre Sport guard (pozri tabuľku nižšie). Začína sa na Medium. |
| Sport guard | ručne | Tri úrovne podľa krokov (mierna, guard, dlhá). Počas pohybu: temp bazál **0 %**, SMB 0 (mierna: SMB × 0,8). Po zastavení: krátke pridržanie, potom sa SMB a temp bazál pomaly vracajú na 100 % (30 až 120 minút). Hranice krokov pre úrovne sú päť nastavení pod prepínačom (pozri 6.1). |
| Longer SMB interval after activity | ručne | Po > 1500 krokoch za 3 h a BG < 120 mg/dl (6,7) aspoň 10 min medzi SMB; kým sa ešte hýbeš (> 100/5 min a > 500/30 min, posledný SMB starší než 20 min) aspoň 15 min. |
| Effort protection | ručne | Od 25 krokov/min je SMB menšie, pri svižnej chôdzi (40/min a viac) až ×0,45. Po skončení chôdze ochrana doznieva 30 min (krátka prechádzka) až 120 min (30+ min chôdze). Krátky „výbeh“ (len 5-min okno) zmenší SMB teraz, ale nespustí dlhú ochranu – na to treba 15-min okno. |
| Morning: SMB only after waking | obe | Medzi začiatkom a koncom rannej fázy (default 03:00–10:00) **žiadne SMB, kým sa nenapočíta N krokov za hodinu** (default 150, nastaviteľné). Kým spíš, dawn rise koriguje len temp bazál (ako pri vypnutom SMB). Zobudenie je latch: raz otvorená brána ostane otvorená do konca fázy, aj keď sedíš pri raňajkách. Mimo fázy sa latch resetuje. Bez údajov o krokoch neblokuje nič. Kroky nerozlíšia dawn od jedla – rozlíšia spánok od bdenia; po zobudení rozhoduje tvar rastu (acce_ISF) a deklarácia jedla. |
| Set each step rule by hand | obe | Vyberá formu: vypnuté = krátka forma, zapnuté = ručne. |

**Citlivosť.** Čísla sú päť hraníc krokov pre Sport guard (6.1):

| Sensitivity to steps | Mild: kroky za 60 min | Strong: kroky za 30 min | Strong: kroky za 60 min | Long: kroky za 60 min | Long: kroky za 180 min |
|---|---|---|---|---|---|
| Low | 3500 | 3000 | 6000 | 9000 | 10000 |
| Medium | 2500 | 2000 | 4000 | 6000 | 7000 |
| High | 1800 | 1400 | 2800 | 4200 | 5000 |

Medium má predvolené hodnoty piatich nastavení. Pri vyššej citlivosti stačí Sport guardu menej
krokov: spustí sa po kratšej alebo pomalšej chôdzi, takže inzulín pridrží častejšie. Rýchly nástup
(400 krokov za 5 min a 800 za 10 min) je pri všetkých troch rovnaký, takže svižná chôdza (80 krokov
za minútu a viac) spustí guard asi po 10 minútach pri každej citlivosti. Dlhší interval SMB
a Effort protection sa s citlivosťou nemenia. Low a High sú prvý odhad (asi 1,5-násobok
a 0,7-násobok hodnôt Medium). Na telefóne ešte nie sú vyskúšané.

**Dve formy a čo beží:**

- Každá forma má vlastné prepínače a čísla a používa sa len tá, ktorú vidíš na obrazovke. Druhá
  ostáva uložená a vráti sa, keď prepínač zmeníš.
- Zmena formy teda môže zmeniť, čo beží. Po zmene prepínača skontroluj, ktoré pravidlá sú zapnuté.
  Nová inštalácia, ktorá zapne **Set each step rule by hand**, nájde tri samostatné prepínače vypnuté.
- Krátka forma spúšťa vždy všetky tri pravidlá, s hranicami krokov podľa citlivosti. Nepoužíva
  hranice, ktoré si nastavil ručne, a spustí aj pravidlo, ktoré si mal ručne vypnuté.
- Aktualizácia sama nič nezmení. Telefón, ktorý mal niektoré z troch pravidiel zapnuté, ostáva
  „ručne“, s vlastnými prepínačmi a hranicami. Appka si to uloží pri štarte pluginu. Takému telefónu
  zároveň zapne **Activity protection** – pre deň, keď si vyberieš krátku formu: pravidlá potom ostanú
  zapnuté a nevypnú sa všetky v tej chvíli.
- Súbor nastavení zo staršieho zostavenia prepínač formy nemá, takže import formu telefónu nezmení.
  Telefón v krátkej forme ostáva v krátkej forme: samostatné pravidlá zo súboru sa uložia, ale
  nepoužívajú sa. Na novej inštalácii dá taký súbor formu „ručne“, ak má niektoré z troch pravidiel
  zapnuté.

V logu loopu je riadok `steps: steps (watch) 5m=… 10m=… 30m=… 60m=… 180m=…; …` (`phone`, ak je zdrojom telefón; všetky okná sú súčty). V krátkej forme riadok začína citlivosťou: `steps: activity protection medium; steps (watch) …`. V dôvode (reason) sú texty
`afterglow …` a `sport guard: …` (pozri 6.1), `effort x0.62: SMB 0.80 -> 0.40U` alebo `Waiting …`.

Bezpečný štart: najprv len zdroj krokov (prepínač **Use the phone as step source**) a deň-dva sleduj
graf krokov. Potom zapni **Activity protection** s citlivosťou Medium a čítaj riadok `steps:` v logu
loopu: ukazuje sumy krokov a čo pravidlá urobili. Ten riadok je v logu, len kým je niektoré pravidlo
zapnuté. Ak chceš ísť pomalšie, nastav pravidlá ručne a zapni najprv **Effort protection**
(najmiernejšie, plynulé), potom **Sport guard**.
Upstream automatizácia s triggerom „Steps count“ + akciou „Start temp target“ nahrádza AIMI pravidlo
„cieľ 130 pri aktivite“, preto také pravidlo tu nie je.

Pre vývojárov: `openAPSAutoISF/steps/` – `StepBuckets.kt` (minútové koše, sumy okien),
`PhoneStepCounter.kt` (rozhranie; `AndroidPhoneStepCounter` v androidMain, iOS a desktop vracajú
„nedostupné“), `AutoIsfSteps.kt` (ukladanie do DB, čítanie, pamäť), `StepsActivityRules.kt`,
`EffortActivityBelief.kt` a `WakeGate.kt` (čisté pravidlá, testy v `commonTest`). `determine_basal` dostáva
`steps_activity: StepsActivity`. Kľúče `autoISF_steps_*` v `BooleanKey` a `IntKey`. Dve formy nastavení: `AutoIsfStepsMode` v `core/keys` hovorí, ktorá forma platí, a pýta sa ho obrazovka nastavení aj loop. `StepLevels.kt` má tabuľku citlivostí a `StepRules` – pravidlá, ktoré použije jeden beh. Číta ich `AutoIsfSteps.rules()`; `AutoIsfSteps.prepareForms()` beží pri štarte pluginu. Kľúče krátkej formy sú `autoISF_steps_protection`, `autoISF_steps_level` a `autoISF_steps_by_hand`. `AutoIsfSteps.windows` vyberá zdroj (`StepSource`) a číta riadky z hodiniek ako súčty: `watchSendsSums` rozlíši dve formy z hodiniek, `StepWindows.fromWatchBlocks` sčíta bloky staršej appky v hodinkách a `StepWindows.fromWatchSums` prevezme súčty novšej. Sport guard je `ActivityAfterglow.kt`
(čistý, pamäť drží `AutoIsfSteps`); limit temp bazálu beží po výpočte dávky v
`DetermineBasalAutoISF.limitBasalBySteps`.

### 6.1 Sport guard podrobne

Starý guard sa uvoľnil hneď, keď bolo 5 minút 0 krokov, a dávkovanie skočilo späť na 100 %. Teraz
má tri úrovne a pomalý návrat.

Hranice krokov sú nastavenia pod **Sport guard**, ktoré vidno, keď sú pravidlá nastavené ručne (čísla
nižšie sú predvolené). V krátkej forme určuje všetkých päť voľba citlivosti (pozri tabuľku v kapitole 6). Každé má povolený rozsah,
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
| Rise (vzostup) | ako tvrdo loop zasiahne, keď glykémia stúpa, a aké veľké môžu byť jeho SMB | miernejšie | tvrdšie |
| Plateau (plató) | ako tvrdo loop zasiahne, keď glykémia ostáva vysoko | miernejšie | tvrdšie |

Každý posuvník má deväť polôh, od −4 do +4. Nová inštalácia má oba na 0.

*Rise* je stupnica typu jedla: poloha −4 pre jedlo s veľmi malým množstvom sacharidov, poloha 0 pre
bežné zmiešané jedlo, poloha +4 pre sladké jedlo.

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
  samotnú hodnotu, preto si pred použitím pozri tabuľku nižšie. Analýza zatiaľ nenavrhuje krok,
  keď poklesy vychádzajú z veľkosti SMB, hoci *Rise* túto veľkosť mení.

**Tabuľka.** Posuvník *Rise*:

| Poloha | −4 | −3 | −2 | −1 | 0 | +1 | +2 | +3 | +4 |
|---|---|---|---|---|---|---|---|---|---|
| bgAccel_ISF_weight | 0,05 | 0,07 | 0,09 | 0,12 | 0,15 | 0,19 | 0,24 | 0,31 | 0,40 |
| pp_ISF_weight | 0,010 | 0,015 | 0,020 | 0,025 | 0,030 | 0,040 | 0,050 | 0,070 | 0,090 |
| autoISF_max | 1,4 | 1,4 | 1,4 | 1,4 | 1,4 | 1,45 | 1,5 | 1,55 | 1,6 |
| smb_delivery_ratio_max | 0,50 | 0,58 | 0,65 | 0,73 | 0,80 | 0,80 | 0,80 | 0,80 | 0,80 |
| smb_max_range_extension | 1,0 | 1,5 | 2,0 | 2,5 | 3,0 | 3,5 | 4,0 | 4,5 | 5,0 |
| jedno SMB najviac, v minútach bazálu | 30 | 45 | 60 | 75 | 90 | 105 | 120 | 135 | 150 |

Posledný riadok platí pre nastavenia AAPS **Max minutes of basal to limit SMB** a **UAM max minutes
of basal to limit SMB** na hodnote 30, čo je ich predvolená hodnota. Easy tuning tieto dve nastavenia
nemení. S hodnotou 60 je každé číslo posledného riadku dvojnásobné.

- `autoISF_max` je strop každého faktora, aj toho, ktorý mení *Plateau*.
- `smb_delivery_ratio_max` je podiel potrebného inzulínu, ktorý dá jedno SMB, od 0,2 mmol/l nad
  cieľom.
- Poloha −4 má časť SMB ako bežný AAPS. Poloha +4 má hodnoty autorových vlastných plných nastavení,
  s vyššou váhou zrýchlenia.

Posuvník *Plateau*:

| Poloha | −4 | −3 | −2 | −1 | 0 | +1 | +2 | +3 | +4 |
|---|---|---|---|---|---|---|---|---|---|
| higher_ISFrange_weight | 0,20 | 0,25 | 0,30 | 0,35 | 0,40 | 0,50 | 0,60 | 0,70 | 0,80 |

*Plateau* mení len váhu výšky glykémie. Začína pôsobiť asi 1,1 mmol/l nad cieľom. Pri glykémii
2,8 mmol/l nad cieľom zosilní ISF o 8 % na polohe −4, o 15 % na polohe 0 a o 30 % na polohe +4.
Krok nad polohou 0 je dvakrát väčší než krok pod ňou. Faktor nikdy neprekročí strop `autoISF_max`
a ten určuje posuvník *Rise*. Do polohy 0 posuvníka *Rise* je strop 40 %: *Plateau* +2 naň narazí
asi 4,7 mmol/l nad cieľom, *Plateau* +4 asi 3,3 mmol/l nad cieľom. Na polohe +4 posuvníka *Rise* je
strop 60 % a *Plateau* +4 vystúpi najviac na 56 %, od asi 5 mmol/l nad cieľom.

Pevné, žiadny posuvník ich nemení:

| Nastavenie | Hodnota | Poznámka |
|---|---|---|
| autoISF_min | 0,7 | |
| bgBrake_ISF_weight | 0,10 | brzda, keď sa rast spomaľuje; žiadny posuvník ju neoslabuje |
| lower_ISFrange_weight | 0,3 | |
| dura_ISF_weight | 0,05 | dĺžka plató; nie je na posuvníku, lebo pri plató skoro vždy rozhoduje výška glykémie |
| Blended BG ISF weight | 0,0 | vypnuté |
| iob_threshold_percent | 80 % | účinkuje len so zapnutým *SMB pri párnom cieli*, ako vždy |
| smb_delivery_ratio_min | 0,5 | na cieli a pod ním |
| smb_delivery_ratio_bg_range | 0,2 mmol/l | odtiaľ vyššie platí podiel z posuvníka *Rise* |

**Prečítaj si pred použitím:**

- Čísla sú štart. Nikto ich neoveril ako dávkovanie pre teba. Ak je pre teba AutoISF nový, začni
  s *Rise* na −4 a *Plateau* na 0, posúvaj jeden posuvník o jednu polohu a sleduj pár dní.
- *Rise* mení veľkosť SMB. Na polohe −4 je časť SMB ako v bežnom AAPS: polovica potrebného inzulínu
  a SMB najviac ako 30 minút bazálu. **Už poloha 0 je ostrejšia než bežný AAPS:** až 80 % potrebného
  inzulínu v jednom SMB a SMB veľké až ako 90 minút bazálu. Na polohe +4 môže byť jedno SMB veľké
  až ako 150 minút bazálu.
- Najväčšie SMB rastie s tvojím bazálom a s dvoma nastaveniami minút. Pri bazále 1 U/h a minútach
  na 30 môže byť jedno SMB na polohe +4 až 2,5 U. Pri minútach na 60 až 5 U. Obe nastavenia si
  skontroluj skôr, než Easy tuning zapneš.
- Posuvník sa sám nevracia. *Rise* na +4, zabudnutý po sladkom jedle, je rovnako silný aj pri
  ďalšom, ľahkom jedle.
- Ani poloha +4 sama nepokryje veľké sladké jedlo. Loop stále reaguje až na rast glykémie. So
  zapnutým *SMB pri párnom cieli* sa SMB zastavia, kým je aktívny inzulín nad 80 % tvojho max IOB.
- Prepínače AutoISF (SMB, UAM, *SMB pri párnom cieli*, pravidlá krokov, ...) ostávajú, ako si ich
  nastavil. Easy tuning mení len tých 15 čísel.

Pre vývojárov: `AutoIsfEasy.kt` (tabuľka), `AutoIsfValues.kt` (jediné miesto, ktoré číta 15 čísel:
tabuľka alebo nastavenia), kľúče `autoISF_easy_mode`, `autoISF_easy_rise`, `autoISF_easy_plateau`,
pravidlo `AutoIsfVisibility.FULL_SETTINGS` v `core/keys`, ktoré skrýva plné nastavenia.

### 8.1 Meal buttons (tlačidlá jedla)

Loop bez ohláseného jedla zasiahne až po raste glykémie, takže jeho inzulín prichádza neskoro. Meal
button povie loopu o jedle jedným bolusom. Stanú sa dve veci:

1. Podáš bolus cez AAPS.
2. Na nastavený čas loop používa polohy *Rise* a *Plateau*, ktoré si dal tomu druhu bolusu. Polohy
   posuvníkov v tom čase nepoužíva.

Meal button má dva druhy:

- **Okno Insulin z AAPS.** Dávku zadáš pri každom jedle. Jedna dvojica polôh platí pre každú dávku.
- **Tlačidlo QuickWizard z AAPS.** Jeho dávka je pevná. Každé tlačidlo má svoju dvojicu polôh.

Bolus podáva AAPS, so svojím bežným potvrdením a so svojimi bežnými limitmi. Cadence pridáva len
tie dve polohy. Nepočíta žiadnu dávku a žiadnu dávku nepodáva. Meal buttons fungujú len so zapnutým
Easy tuningom. Keď nie je zapnutý žiadny riadok, všetko je ako predtým.

**Nastavíš to raz:**

1. Daj tlačidlo na lištu hlavnej obrazovky cez **Configure QuickLaunch**. Pre okno Insulin pridaj
   tlačidlo **Insulin**. Pre pevné dávky najprv otvor **Manage → QuickWizard** a sprav jedno
   tlačidlo pre každú veľkosť jedla, napríklad *Malá*, *Veľká* a *Väčšia*. Vyber režim **Insulin**
   a nastav jednotky. Potom tlačidlá pridaj zo skupiny *Quick Wizard*.
2. Otvor obrazovku AutoISF, kartu **Meal buttons**. Karta ukáže riadok **Insulin dialog** a všetky
   tvoje tlačidlá QuickWizard. Riadok zapni a nastav mu dve polohy, *Rise* a *Plateau*. Riadok
   začína s polohami posuvníkov, takže samotné zapnutie nič nezmení.
3. Na tej istej karte nastav **Keep the steps for**: 30 až 240 minút, na začiatku 120. Čas je
   rovnaký pre všetky riadky.

**Použitie:** podaj bolus. Ťukni na **Insulin**, zadaj jednotky a potvrď. Alebo ťukni na svoje
tlačidlo QuickWizard, prečítaj si dávku a potvrď. Od potvrdenia loop používa polohy toho riadku.
Posuvníky sa nepohnú. Nadpis karty *Easy tuning* hovorí napríklad *Meal button Veľká: Rise +4,
Plateau +2* a poznámka hovorí, dokedy. V logu je riadok, ktorý začína
`AutoISF meal button in force until 13:45`.

**Polohy tlačidla skončia a znova platia posuvníky:**

- keď uplynie nastavený čas,
- keď ťukneš na **End now** na karte *Easy tuning*,
- keď posuvník dostane novú polohu, na karte alebo v nastaveniach,
- keď Easy tuning vypneš.

Ak podáš druhý bolus zo zapnutého riadku, kým platí prvý, platí posledný bolus.

**Tlačidlo na lište.** V AAPS majú všetky inzulínové tlačidlá QuickWizard rovnakú ikonu. V Cadence
lišta ukazuje množstvo tlačidla QuickWizard ako číslo a pod ním názov tlačidla. Inzulínové tlačidlo
ukazuje svoje jednotky. Sacharidové tlačidlo a tlačidlo Wizard ukazujú svoje gramy sacharidov. Číslo
nemá jednotku. Dlhé podržanie ukáže názov a množstvo s jednotkou. Tlačidlo **Insulin** má ďalej
svoju ikonu. Toto je jediná zmena mimo pluginu AutoISF. Je vždy zapnutá a nemení žiadnu dávku.

**Prečítaj si pred použitím:**

- Polohy platia od chvíle, keď potvrdíš OK. Platia aj vtedy, keď pumpa potom bolus nepodá. Ak bolus
  zlyhá, ťukni na **End now** alebo podaj bolus znova.
- Riadok *Insulin dialog* ráta každý bolus z toho okna. Ráta sa aj korekčný bolus a aj bolus, ktorý
  okno len zaznamená. Ak bolus nebol k jedlu, ťukni na **End now**.
- Tlačidlo QuickWizard sa ráta aj vtedy, keď ho použiješ z hodiniek. Bolus, ktorý zadáš na
  hodinkách, sa do riadku *Insulin dialog* neráta.
- Tlačidlo QuickWizard podá svoju pevnú dávku. Neriadi sa tvojou glykémiou ani aktívnym inzulínom.
  Limit bolusu z AAPS platí pre každý bolus a potvrdenie ukazuje dávku po limite.
- Bolus zvýši aktívny inzulín. So zapnutým *SMB pri párnom cieli* sa SMB zastavia, kým je aktívny
  inzulín nad 80 % tvojho max IOB, nech sú polohy akékoľvek. Po veľkom boluse loop nejaký čas nemusí
  dať žiadne SMB.
- Vyššie polohy *Rise* robia SMB po boluse väčšie, pozri tabuľku vyššie. Začni s malou dávkou
  a s polohami blízko polôh tvojich posuvníkov. Sleduj pár jedál, kým pôjdeš vyššie.
- Hlavná obrazovka neukazuje, že meal button platí. Pozri si nadpis karty *Easy tuning*.
- Loop hľadá bolus z okna Insulin na začiatku každého behu. Karta *Easy tuning* ho hľadá pri
  otvorení a potom každých 30 sekúnd.
- Nová hodnota **Keep the steps for** a nové polohy riadku platia hneď, aj pre meal button, ktorý
  práve platí. Riadok, ktorý zapneš, ráta aj bolus podaný predtým, ak je ešte v nastavenom čase.
- Kým meal button platí, karta analýzy (kapitola 2) nenavrhuje krok posuvníka. Po jeho konci
  analýza používa len behy po konci, ako po každej zmene hodnôt.
- Export nastavení obsahuje aj nastavenia meal buttons.

Pre vývojárov:

- `mealButtons/MealButtons.kt`: pravidlá, textový formát nastavení a trieda, ktorej sa loop pýta.
- `PreferencesMealButtonStore.kt`: číta tlačidlá QuickWizard a časy ich použitia z nastavení AAPS.
  Nič tam nezapisuje.
- `UserEntryInsulinDialogBoluses.kt`: číta záznamy používateľa z AAPS s akciou `BOLUS` a zdrojom
  `InsulinDialog`. Nič tam nezapisuje. `MealButtons.refresh` si drží čas posledného z nich.
- `AutoIsfValues.mealHold` dáva polohy loopu. Kľúč je `autoISF_meal_buttons`.
- Lišta: `QuickLaunchResolver.resolveTileText` a `ToolbarTextTile` v `QuickLaunchToolbar.kt`.
