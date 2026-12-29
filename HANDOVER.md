# Booky — system and handover (version 1.66.0)

Read this first when you start a new session on Booky. It says what the app is, how it is built and shipped, how the code is laid out,
what Bader wants, the traps already hit, and what is open.

## 1. What Booky is

A Kotlin Android app, package `com.pdfreader.app` (the GitHub repo is `acdcteam15-prog/kitaab`; never call the app "Kitaab", it is **Booky**).
It is a personal PDF reader (Google Drive library, reading progress synced between two phones) plus a Quran section, prayer times, azkar,
tafsir, widgets and a read-aloud mode for scanned Arabic books. Since 1.56 it is meant to be given to other people too: everybody uses
their own Google account and Drive, or none. Arabic-first (RTL), English as the second language.

## 2. How Bader works (follow this)

- He **never uses Android Studio or a command line**. GitHub Actions builds and signs; Windows wizards (`START-HERE.bat`, `Rebuild-APK.bat`, run through his Remoty app) push the code and publish; the app **updates itself from GitHub Releases** (Settings → Update, resume and background download).
- Work is delivered as **zips with the top folder `Booky/`**: a *changes zip* (only changed or new files, same folder structure, paste over the project) and a *full-app zip*. When a file is edited, return the full new version. Always say plainly that **nothing was compiled or run** (the sandbox cannot build the app).
- If a build fails he pastes `build-error.txt`: fix every error and re-deliver one zip with the same file name.
- Do not ask him for release notes or the `[required]` flag; fill `RELEASE-NOTES.txt` and `CHANGES.md` yourself and bump `version.properties` (`VERSION_NAME`; versionCode = `VERSION_CODE_OFFSET` 5000 + the GitHub run number). `RELEASE-NOTES.txt` holds ONLY the current release (not a growing list): an Arabic block of bullets, a blank line, then the same bullets in English; the update screen is titled "Features and enhancements · المزايا والتحسينات".
- Preferences: Android apps never write on the C drive; never use Firebase "Damam"; no old libraries; ask pop-up questions (AskUserQuestion) when a choice is really his; prefers medium updates (one fix plus a few features); tests on real phones and sends screenshots or Logcat.
- Do not suggest these again (he said so, December 2026): saving a tafsir passage to notes, comparing two tafsirs, tapping a * in the azkar for its footnote, a prayer log.
- Sandbox layout used so far: repo `/home/claude/repo`, source root `app/src/main`, output zips `/home/claude/out`.

## 3. Build, release, update

- `.github/workflows/build.yml` (tests + debug APK) and `release.yml` (signed release APK to GitHub Releases, small-patch deltas via `.github/scripts/make_patches.py`, `version.json` via `make_version_json.py`). apksigner falls back to the apksig library if missing.
- `google-services.json` is not in the repo; it is read from a GitHub secret.
- In-app updater: package `update/` (UpdateEngine, UpdateFlow, Delta patches, UpdateDownloadService with resume, UpdateInstaller, UpdateWorker for background checks). Reference design: Bader's AIy app.
- Toolchain: AGP 8.6.0, Kotlin 2.0.21, KSP 2.0.21-1.0.28 (KSP 2.1.x broke Room), Room 2.8.5, media3 1.11.1, Firebase BoM 35.0.1. PDF viewer: `com.github.asadwaheed1:AndroidPdfViewer:v3.2.0-beta06` (JitPack).

## 4. Code map (`app/src/main/java/com/pdfreader/app`)

| Package | What it holds |
|---|---|
| `ui/home` | `HomeActivity` (greeting + gear, prayer card with the sun path, Now cards, day tiles with rings, Continue, ayah of the day), `LibraryActivity` (books grid, shelves, search, sort, reading summary) |
| `ui/reader` | PDF reader (`ReaderActivity`), highlights, bookmarks, crop, page turn, brightness |
| `ui/settings` | `SettingsActivity` (every setting of the app: sections that open one at a time, search; rows in `SettingsModel`), `BackupUi`, `StorageUi` |
| `ui/notes` | `NotesActivity`: all highlights, notes, bookmarks; open at page; share as text |
| `ui/base` | `L.t(en, ar)` language helper, `Themes`, `BaseActivity`, `Motion` |
| `quran` | Mushaf pages (`MushafPageView`), reader, fonts (`QuranFonts`), audio (`QuranAudio`, `QuranPlaybackService` with sleep timer), state/sync (`QuranStore`, `QuranSync`), khatma, memorisation, search, widgets |
| `prayer` | `PrayerCalc` (pure, unit-tested), scheduler, adhan service, settings, Qibla, month table, widgets |
| `azkar` | offline azkar (assets/azkar JSON), reader, reminders, progress (`AzkarStore`) |
| `tafsir` | nine sources (`TafsirSources`; Muyassar built in, others from a one-time 214 MB database), per-source tabs switch |
| `voice` | read-aloud from OCR text synced through Drive |
| `data` | Room `AppDatabase` v6 (ReadingProgress, Bookmark, BookCategory, SyncEvent, Highlight), repositories, Drive sync (`DriveStore`, `ProgressDoc`, `SyncMerge`), `backup/BackupManager` |
| `sync`, `worker` | Firebase realtime notification + WorkManager jobs (sync, download, upload) |
| `widget` | home-screen widgets (`BookyWidgets.kt`: next prayer, prayer list, streak, ayah, shelf, azkar progress; `ReadingWidget`) |
| `ui/setup` | `BookSetupActivity` (steps for a new person), `AddFromLink` |
| `share` | `ShareBook`, `ShareCards`, `ShareFiles`, `InviteActivity` |
| `update` | self-update (see section 3) |

A new theme needs: a day and a night style in `themes_palettes.xml`, an entry and an Arabic name in `Themes`, and a recipe in `Gradients`. Ask `Themes.active(ctx)`, never `prefs.colorTheme`. Card corners: `?attr/kRadiusCard` in XML, `rounded()` in code.
Theme attributes (use these, not raw colours): `kBackground, kSurface, kBrand, kAccent, kAccentDark, kTextPrimary, kTextSecondary, kTextOnAccent, kOnPrimary, kOnPrimarySoft, kOnPrimaryFaint, kHeroStart, kHeroEnd, kDivider, kPrimary, kCardBg`.
Quran, prayer, notes and settings screens read the same palette through `QuranThemes.current(ctx)` (`ink, inkSoft, accent, surface, onAccent, bg`).
Palettes: `res/values/themes_palettes.xml` (day) and `values-night` (night). Every user-visible string goes through `L.t(en, ar)` or paired `strings.xml` / `values-ar`.

## 5. Data and sync

- Drive layout: user's My Drive → `books` → folder named with the name typed at first start → PDFs. All progress lives in **one `progress.json`** (latest save wins per book).
- Never write anything personal under a typed name in Firebase: use `SyncKey` (`booky/<key>`). A guest (`prefs.isGuest`) has no key and no Drive.
- Drive access goes through `DriveAccess`; never ask for the full scope at sign-in. With `drive.file` Booky sees only files it made.
- A book with an id `local-*` has no copy anywhere else: every delete must say so (`LocalBooks.onlyCopyNote`).
- Pipeline: close book → Drive push → Firebase timestamp → other device's listener (`KitaabApplication`) → Drive pull → Room → Flow refresh. Startup pushes any `isSynced=false` rows.
- Quran state (position, marks, notes, khatma, wird) is JSON synced like progress. Backup (Settings → Backup and restore) writes everything non-PDF, including the Quran state, with a preview before restore.
- Quran audio: everyayah.com, one mp3 per ayah, cached in `filesDir/quran_audio`; Warsh, Qalun and Shu'ba recitations are sliced files downloaded on first use.

## 6. Quran fonts and licences

KFGQPC Uthmanic Hafs and Colour Tajweed (unmodified), Scheherazade New (OFL), Noorehuda Indopak (free distribution). PDMS Saleem is **not** bundled (distribution forbidden). Licences in `assets/quran/fonts/FONTS-LICENSES.txt`.

## 7. Traps already hit (do not repeat)

- `SwipeRefreshLayout` with `wrap_content` inside a scroller collapses to zero: use `match_parent`.
- A collapsing header with a small height hid the greeting (alpha and scrim logic); the Home header is now a plain one-line bar, do not make it collapsing again.
- Widgets are RemoteViews: no plain `<View>` (use `ImageView` with a background colour), no custom views, no `?attr`. A bad preview shows "Couldn't add widget" in the picker. Kotlin names: `isBaselineAligned`; `Intent.setClipData` returns Unit (do not chain it).
- Sunnah cards follow the **book's print** word for word (spelling too); only the blessing formula is written ﷺ and count words ("ثلاث مرات") become the card counter. Never "fix" spelling in `tools/sunnah_data*.py`.
- Do not call `loadBooks()` from both `onCreate` and `onResume`; guard double taps that open a book; guard sync pulls against overwriting unsynced local progress.
- RTL page numbers: fill `rtlTotalPages` before `onPageChange` fires.
- Firebase callbacks in coroutines need a resume path on every branch.
- Never put a bare ۝ in a text: it is an empty ring. Use `QuranFonts.endMark` inside `QuranFonts.marks`, in the Quran font.
- A custom page-flip animation was abandoned (it broke touch handling); use the library's native one.
- Keep a function named `typeface()` out of classes that extend `TextView`-like members (name clash): `QuranFonts.load` exists for that reason.
- In a `companion object` of an Activity, `MODE_PRIVATE` must be written `android.content.Context.MODE_PRIVATE`.
- When splicing code into Settings with scripts, check the old row was really removed (a leftover referenced a deleted function once).
- Quran full screen: keep the page number at the page foot, never in the top line under the camera.
- King Fahd fonts draw U+06DF as a big dotted ring with a black dot; use U+06E0 for them (`QuranFonts.fix`). Never animate `tvGreeting` (alpha 0 left it invisible).
- Show Quran text only through `QuranFonts.fix`; stored text is never changed.

## 8. State at this handover

Delivered and **never built or run** since 1.15 (no build report received): 1.18.1 to 1.21.2 (see CHANGES.md) and then:
1.21.3 (silent-letter sign), 1.21.4 (Home greeting no longer hidden by the intro animation), 1.22.0 (Notes page: search, colour filter, share a book as an HTML page; Quran word meanings by long-press, fetched once from api.quran.com and cached in `filesDir/quran_words`), 1.22.1 (silent-letter sign U+06DF is shown as U+06E0 in the King Fahd fonts, through `QuranFonts.fix`; Home spacing and tile polish; soft press on every MaterialButton in `Motion.enter`).
1.22.2 (library loading shimmer via `ui/base/Shimmer.kt`, bookmark haptics).
1.31.0 (verses inside azkar text are exact mushaf words between ﴿ ﴾ and are drawn by `quran/QuranSpans.kt` in the Quran-tab font; keep writing new verses this way; Setup-Kitaab.ps1 no longer waits for Enter when a google-services.json already exists; s_sleep «الأمن» typos fixed).
1.32.0 (4 adhans `res/raw/adhan_*.mp3` via `PrayerAdhans` in PrayerTones.kt, stored as "raw:adhan_n" in `PrayerStore.adhanFile`; 7 tones `notif_*.mp3` in `PrayerTones.all`; `showQuranSheet` keeps one sheet per screen and swaps content in place (`QuranSheetHost`), choices are pages via `showQuranChoices`; do not open an AlertDialog from a sheet row; six duaa `q` cards trimmed).
1.33.0 (Duaa page `DuaaActivity` from a Home tile; sections with `duaa = true` live there, not in the Azkar hub; long-press copy via `AzkarCards.copyText`; item-list cards scroll instead of squeezing; reader restarts at card 1 after the last card).
1.34.0 (azkar card fonts and sizes in `azkar/AzkarFonts.kt`, chosen from the reader menu; bilingual latest-release-only notes; the note travels as base64 through `gh workflow run`).
1.35.0 (no sentence that mentions ابن حجر / العسقلاني anywhere in the app, same as النووي; do not add either name in new azkar, duaa or sunnah material).
1.36.0 (own icon per section: Home ic_h_*, sections ic_s_* set in AzkarModel.kt, keep them unique; Home tiles fill their gradient; when removing a scholar, remove only his mention and keep the other sources in the same footnote).
1.37.0 (Gradients.kt has one recipe per theme key; add a recipe when you add a theme; code-built screens get it through rounded(th.surface/th.bg/…), so never fill a card with a flat colour by hand).
1.38.0 (Home = six equal tiles; only the tones n1-n7 exist; texts are checked for hamza, ى/ي and ة/ه against the clean corpus before release; the blue-marked items the user draws on screenshots are removed).
1.39.0 (Library header is one MaterialCardView `cardWeeklySummary`: goal ring, reading line with streak, week row, sync line only when pending; Reading stats and Shelves are menu items `action_stats`, `action_shelves`).
1.42.0 (khatma wird = `Khatma.wirdToday/remainingToday(today, readToday)`, never "position vs plan"; Sunnah chapter tiles drag-to-reorder via `azkar/ReorderGrid.kt` + `SunnahStore.chapterOrder`; Rawatib tick widget `widget/SunnahWidget.kt` + `SunnahTickReceiver`, ids `wsu*`/`wsd*`).
1.43.0 (a tone on a silent phone is played by the app: `PrayerTones.playAlarm` on a silent channel `ALARM_CH`, never rely on a channel sound for silent mode; slim Rawatib widget `SunnahMiniWidget` ids `wsm*`; sync log: cancellation is rethrown, connection trouble = one calm line / 30 min).
1.44.0 (UAE prayer times: printed Awqaf table `UaeOfficialTable` is exact for 1 Jan 2026 - 30 Apr 2027, extend it by copying months from awqaf.gov.ae/prayer-times; other dates use the NOAA `rawHoursPrecise` formula; month-table day sheet shows iqama).
1.45.0 (iqama minutes are a setting `PrayerStore.iqama`; lock-screen countdown = `PrayerCountdown` chronometer notification refreshed from `PrayerScheduler`; "match official" resets extra minutes).
1.46.0 (stop marks: `assets/quran/waqf.txt` + `QuranWaqf`, `QuranData.ayat` returns the marked text, signs are appended to words without a space so word indexes never change; Quran-only background `QuranBackground`/`QuranThemes.reader`; iqama notification = `PrayerCountdown.iqama`, only from the adhan to the iqama).
1.51.0 (`MainBar`, `res/font/booky_ui`, `TextStyle.face`, `TafsirListen` + `TafsirListenService`, `WidgetPictures`, `QuranFonts.marks`).
1.52.0 (`quran/AyahCard` is the only frame for a single ayah; `TafsirText.withoutOpeningAyah`).
1.50.0 (tafsir: `SwipeScrollView`, `TafsirSearchActivity`/`TafsirFold`, `TafsirVoice`; Friday: `PrayerStore.wait/name/khutbah`; widgets: `PrayerCountdown.waiting`).
1.49.0 (one notification after the adhan: see `PrayerCountdown.iqama/withAdhan`; tafsir editors' notes `¬…¥` removed by `TafsirText.clean`; keep its regexes ICU-safe: escape braces and brackets inside sets).
1.48.0 (iqama: `PrayerCountdown.iqamaNow` feeds the notification, Home and `PrayerRing`; styles `iqamaStyle`; `IqamaReceiver` tick/hide; event IQAMA=13; notification layouts have no plain View; «لا» marks `waqf_la.txt` + `QuranWaqf.la`; footnote marks are drawn as stars by `AzkarNotes`, keep typing "(1)" in the JSON).
1.47.0 (khatma % counted in mushaf pages: `QuranIndex.pageTable/pageFraction`, `Khatma.percent/pagesLeft`; sajda line above the word: `QuranSajda` + `MushafPageView`; iqama countdown: channel `prayer_countdown2` default importance, Android 16 promoted ongoing, older = custom `notif_iqama` chronometer).
1.41.0 (prayer alerts sound on a silent phone: `PrayerStore.loudLevel`, loud channel twins `PrayerTones.channelId(key, loud)` with `USAGE_ALARM`, `PrayerScheduler.notify(loud)`; adhan volume + audio focus in `PrayerAdhanService`; UAE method calculates for the official city point `PrayerCities.officialRef` via `PrayerStore.setup()`, so the times equal the printed table).
1.40.3 (`syncFromPlayer(item, follow)`: never follow the last-played item on connect; `PrayerAdhans.previewChosen`; previews use the media stream).
1.40.2 (Quran home search text goes through `QuranFonts.fix`; `HomeActivity.EXTRA_OPEN_BOOK_ID` opens one book from the shelf widget; prayer widgets use `autoSizeTextType` so texts shrink, never get cut; wide prayer widget = pills `wpc1..5` with name `wpN` + time `wpNt`).
1.40.0 (Widgets: each layout is a FrameLayout with the background ImageView `wBg`; `WidgetTheme.look/finish` draws the theme card gradient at the widget size and colours texts by role with a contrast check; Actions storage: artifacts kept 1 day, debug APK only on manual runs, weekly `cleanup.yml`).
1.30.4 (Mushaf page number drawn beside the surah name in the header, MushafPageView.onDraw).
1.30.3 (QuranFonts.fix swaps U+06ED for the Hafs font; all mentions of النووي removed from azkar JSON; s_clothes typo).
1.30.2 (Home toolbar icons use kTextPrimary via ToolbarThemeOnPage; dua_quran/dua_sunnah/ruqya completed from the book, texts typed from a scanned PDF).
1.30.1 (UAE prayer method fitted to 4 days of the official table: per-time `rounding` + `sunriseAngle` in PrayerMethod; test in PrayerCalcTest).
1.30.0 (azkar reminders: `AzkarAlertStore` + `AzkarReminders` sheets, scheduler kind AZKAR_ALERT=12 with tag, `AzkarSnoozeReceiver` for the 10-minute button, quiet channel `azkar_quiet`; PrayerStore.azkarMorning/Evening/Sleep are only the starting values).
1.29.0 (per-prayer settings: `PrayerStore.pre/silent/silentDelay(p)` with fallback to the old global values, `PrayerSettingsActivity.prayerSheet`; DND starts after `silentDelay` (default 3 min); notification icons ic_stat_* per kind via `notify(icon=)`; Memorisation icon in the Quran top bar, not in Settings).
1.28.0 (gradients: `ui/base/Gradients.kt` + `accentFill/surfaceFill/pageFill` in quran/QuranUi.kt; use these instead of `rounded(th.accent/th.surface…)` for new screens; `BaseActivity` calls `Gradients.apply` and recreates when `ReaderPrefs.gradients` changes; widget text +4sp, prayer widget chips, next-prayer widget 2x2).
1.27.3 (widget layouts must not contain a plain View: RemoteViews rejects it, use ImageView for strips and lines).
1.27.2 (Sunnah cards keep the book's own spelling, no corrections; only ﷺ replaces the printed formula).
1.27.1 (Kotlin: use isBaselineAligned; Intent.setClipData returns Unit, do not chain).
1.27.0 (ShareReceiverActivity trampoline -> LibraryActivity.ACTION_ADD_SHARED -> stagePickedPdf; same path as the + button).
1.26.0 (SunnahStore holds Rawatib ticks, reminder settings, TRIGGERS table and pick(); SunnahActivity/SunnahReminders; PrayerScheduler kinds 9-11 with PrayerEvent.tag; Home tile tileSunnah; content in tools/sunnah_data1-6.py).
1.25.4 (widget previewLayout files res/layout/widget_*_preview.xml must mirror their widget layout ids; WidgetKit.cover for sharp covers; Daily Sunnah part 5 in tools/sunnah_data5.py).
1.25.3 (Daily Sunnah part 4: salah_f..drink in tools/sunnah_data4.py).
1.25.2 (Daily Sunnah part 3: adhan..salah_q in tools/sunnah_data3.py).
1.25.1 (Daily Sunnah part 2: chapters toilet..mosque in tools/sunnah_data2.py).
1.25.0 (Daily Sunnah: `AzkarSection.sunnah`, assets/azkar/s_<id>.json built by tools/make_json.py from sunnah_data*.py; PDF guide `sunnah1000` needs azkar-guide-sunnah.pdf in the guides release).
1.24.3 (DAO list/count/sync queries skip bookId `azkar-guide-%`; keep that when adding queries).
1.24.2 (azkar page = tiles via `tile()`/`grid()`).
1.24.1 (ayah end sign: always `QuranFonts.endMark`, never write U+06DD by hand; Home tile margins are on the inner sides).
1.24.0 (azkar: search `AzkarSearch`, streak `AzkarStore.streak/dayDone`, ring sweep, Ayat al-Kursi first in morning/evening with `data_v` migration, notification permission in `AzkarReminders`).
1.23.0 (all pop-up dialogs restyled as sheets: theme `Booky.AlertTheme`, `SheetDialog.Builder`; use `SheetDialog.Builder(ctx)` for every new dialog, never `AlertDialog.Builder`).
Already in the app (do not rebuild): reader page scrubber with preview, dark pages, themes, four highlight colours.
Expect compile errors on the first build; ask Bader for `build-error.txt` and fix them all in one pass.

1.53.0 (one font: `TextStyle.fontRes`, no font choices anywhere except the Quran tab; Arabic digits through `L.t`, `L.n` and `res/font/booky_ui_ar`, so use these for any new number; `ui/base/FoldColumn` for headers that leave on scroll, never toggle visibility from a scroll listener; `quran/VerseTap`; `utils/ErrorLog`).

1.54.0 (Duha in `prayer/Duha`; `FridayWidget` + `KahfProgress`; widget texts are ImageViews drawn by `widget/WidgetText`: add a size there for every new id, colour with `WidgetText.ink`, never setTextViewText; Bader wants English numbers in widgets, Arabic digits stay inside the app; both Rawatib widgets are 4x1).

1.55.0 (Rawatib of a day = `SunnahStore.units(day)`/`goal(day)`, never the number 12: Friday has 8, nothing before Jumu'ah, two after; `SunnahStore.due` = the group to pray now; iqama follow-up off by default, screens ask `PrayerCountdown.waiting`, not `iqamaNow`; Home: `DayPathView`, `RingChip`, sections Now / Your day / Continue; `WorshipBackup` lists the preference files to back up, add new ones there; scheduler kind NEW_DAY=18 redraws the widgets at midnight).

1.57.0 was built by GitHub on 25 December 2026, so everything up to it compiles.

1.66.0 (compass = `QiblaDial` + `Sky`; everything drawn behind or on a widget is in `WidgetArt`, pass `scene`/`at` to `WidgetTheme.finish`; a surah per widget is in `SurahShortcuts`; bookmarks in `QuranState` are shown as "favourites", use `favourites()`; the azkar reader draws `AzkarSimple` unless `AzkarStore.simplePage` is off, then `AzkarPage`. Request codes 7543 and 7550 and activities 25-35 are taken). Not yet built or run.

1.65.0 (full review. The reading reminder is an event of `PrayerScheduler`, never a periodic WorkManager job scheduled at app start. Numbers in Arabic text go through `L.pagesAr`, `L.daysAr` and the like, never "$n صفحة". Files that others read are written to `.part` and renamed. Notification 7241 is taken). Not yet built or run.

1.64.0 (Rawatib ticks only through `SunnahStore.setTicked`, which refuses before the adhan and older than 6 days back; `SunnahCalendar.kt`). Not yet built or run.
1.63.0 (Quran auto scroll: `quran/QuranAutoScroll.kt`, hooked through its `Host` in the reader; section `night` in `assets/azkar/night.json`; notifications also get `.setLargeIcon(Themes.badge(ctx))`; Arabic minutes go through `L.minutesAr`). Not yet built or run.
1.62.0 (daily theme: `ui/base/DailyTheme` + pure `ThemeRotation`, on by default, day starts at Fajr; draw with `Themes.active/accent/pattern`, never the raw preferences; every new notification gets `.setColor(Themes.notifyColor(ctx))`).

1.58.0 (all settings live in `SettingsActivity`: add a `SetRow` to a section, never a new settings screen; prayer rows come from `prayer/PrayerSettings`; link to a section with `SettingsActivity.open`; Al-Kahf is marked by button only, Bader reads it from a printed mushaf, so never count its ayat again; surah rows carry the Meccan / Medinan label through `QRow.meccan`). Built by GitHub on 25 December 2026.

1.59.0 (a new widget = a `BookyWidget` with a `WidgetFace` companion, in `WidgetKit.faces`, with a layout that has `wBg`, an info file, a preview layout with real TextViews and `wpv_*` colours and strings, a label and a description in `widget_strings.xml`, and its receiver in the manifest. In `draw`, set visibility both ways with `show`, take sizes from `box`, and add new text ids to `WidgetText.styles`. Never rename or remove the alias `.ui.auth.LoginActivity`: it is the icon on people's home screens. Request codes 7530-7533, 7540-7542 and activities 16, 17, 20-24 are taken).

1.60.0 (1.59.0 was built by GitHub on 25 December 2026. After changing or adding a theme or an accent run `python tools/make_icons.py`: it makes the launcher icons and the `activity-alias` entries, never edit those by hand. Reader jumps go through `jump()`. Request code 7534 is taken).

## 8b. Daily Sunnah and Share (1.25 to 1.27)

- Book "1000 Sunnah a day and night" = 44 chapters, 299 cards: `tools/sunnah_data1..6.py` (text, typed from the print) → `python3 tools/make_json.py` (run normally, not with `-I`) → `assets/azkar/s_<id>.json`. Verses are the app's mushaf text (checked, "bad verses []").
- UI: Home tile `tileSunnah` → `azkar/SunnahActivity` (Rawatib 12-rak'ah tracker, week dots, sunnah of the day, chapter tiles via `AzkarUi`). `SunnahStore` (prefs "sunnah") keeps ticks and reminder settings; `TRIGGERS` gives each chapter's time (prayer + offset, or clock). `SunnahReminders` is the bell sheet.
- Reminders run through the single-alarm `PrayerScheduler` (`PrayerEvent.tag`, kinds SUNNAH_DAY 9, SUNNAH_CH 10, RAWATIB 11; notification ids 7220, 7390+, 7400+). All off by default.
- PDF guide `sunnah1000` needs `azkar-guide-sunnah.pdf` (14 MB) in the guides release (still to upload).
- Share to Booky: `ui/home/ShareReceiverActivity` (no UI) → `LibraryActivity.ACTION_ADD_SHARED` → `stagePickedPdf`, the same path as the + button. Needs sign-in first; several files = first one only.


## 9b. Enhancements and feature suggestions (from the 1.31.0 review)

Quality and safety
- Add a build-time test that loads every `assets/azkar/*.json`, finds each ﴿…﴾ run and checks it word for word against `quran.txt` (the script used for 1.31.0 is the model); also a test that rejects «الأمن» next to شق/خد/يد.
- Setup script: a `-Quiet` switch that never asks anything (CI-like run), and a short log file of what it did.
- Crash and error log screen in Settings (last 50 exceptions, shareable) to make real-phone testing faster.

Reading
- Reader: continuous scroll position per book remembered per zoom level; two-page spread on tablets and fold phones.
- Search inside all downloaded PDFs at once (uses the existing OCR text files).
- Highlight export to Markdown/Anki cards.

Quran and azkar
- Tap a verse inside an azkar note to open it in the Quran tab (the ﴿…﴾ runs are now easy to detect, `QuranSpans` can add a click span).
- Audio of each azkar card (reciter files from Qurany once ready).
- Hifz review schedule (spaced repetition) in Memorisation, with a daily review reminder.

Polish
- Shared-element animation from the book cover to the reader; haptic tick on page change option.
- Optional Arabic-Indic digits everywhere (one setting).

## 9. Open and planned

- Before sharing: SETUP.md, "Share Booky with other people" (publish the Google app, lock the database).
- Known limit: azkar ticks and prayer settings belong to the phone, not to the person signed in.
- Last build report received: 1.27.0 (two compile errors, fixed in 1.27.1). Phone-test everything since 1.15; report back is awaited.
- Upload `azkar-guide-sunnah.pdf` to the guides release.
- **Qurany** (separate project, not started): local Windows web app that prepares reciter audio (per-ayah timing, per-word timing, per-ayah mp3, release zip) and converts one reading to another; Booky would consume its output.
- Ideas not selected yet: suggestions 2, 4 and 8 from the last list.
- Direction priorities he set: reading experience, annotations, library, sync and backup.

1.61.0 (silencing lives in `prayer/Silence.kt`: never call `setInterruptionFilter` or `ringerMode` elsewhere; silent only during the five prayers, never Sunrise or Duha, and `reconcile` must always be able to give the sound back. On Android 15+ release with `INTERRUPTION_FILTER_ALL` only. Request codes 7106 and 7107 and notification 7240 are taken).
