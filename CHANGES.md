# Booky 1.66.0 — new Qibla compass, three Quran widgets, simpler azkar

- **Compass.** `prayer/QiblaDial.kt` (drawing only) + `prayer/Sky.kt` (sun and moon, pure, tested) + `PrayerQiblaActivity` (sensor, hints). Light ticks from 30 degrees on. Without a rotation sensor the dial is turned by hand.
- **Widgets.** `widget/WidgetArt.kt` draws the light, the star, the sky, rings and the moon; `WidgetTheme.finish(scene, at)` puts it behind every widget. Settings > Widgets has a switch for it (`WidgetPrefs.art`). Streak, azkar and tasbih show rings, Hijri the moon of the day, Next prayer the place of the sun.
- **New widgets** in `widget/QuranWidgets.kt`: `SurahWidget` (surah per widget in `SurahShortcuts`, chosen in `SurahPickActivity`; hold a surah on the Quran page to pin it), `QuranBarWidget`, `SavedAyatWidget`.
- **Favourite ayahs.** The old bookmark data had no screen any more; it is now the favourites: "Favourite" in the ayah menu, tab "Saved" (favourites, then notes). Bookmarks made in old versions show up there too.
- **Azkar.** The hub: one card for the azkar of this time, then two short lists; the PDF guides are one row. The reader: `azkar/AzkarSimple.kt` (words only, hadith and source behind one line), `CountButton`, `CardsLine`. The page like the guide is a choice in the menu, and is still the shared picture. Sharing moved into the menu.
- Checked: type check against the Android libraries (androidx, media3 and others as stand-ins), sun and moon against PyEphem, resource names by script, compass and widget art drawn on a computer. No Android build, no resource compiler and no phone run here.

# Booky 1.65.0 — full review, bug fixes

- 1.63.0 was built by GitHub (build 5087).
- **Reading reminder.** It is now `PrayerEvent.READ_GOAL` on the exact alarm. The WorkManager job was cancelled by the app start it caused itself, so it never ran while the app was closed.
- **Sync.** Two phones writing `progress.json` together lost one phone's update for good. `resendLost` and `applyCloud` mark such rows as not sent and `syncNow` pushes again (`SyncMerge.lost`, tested).
- **Half files.** `DriveRepository.placeWhole` and the cover write to `.part` and rename; `QuranAudio.isCached` checks the whole ayah. Recitation addresses always use Latin digits.
- **Notifications.** The daily theme note is 7241 (7240 is the "phone is silent" one; each removed the other).
- **Clock moved back.** `PrayerScheduler.trustClock`: alarms no longer wait for the old future time.
- **Library.** A book that failed or was deleted and is downloaded again now refreshes the list (finished work is remembered by work id).
- **Statistics.** The week uses the phone's date, not UTC, and its first session counts.
- **Backup.** the plain mushaf settings (`quran_ui`) are included; "ali" no longer sees the backups of "ali_b".
- **Auto scroll.** Back stops it, a pause lets the screen turn off, the title is not rebuilt on every frame.
- **Arabic.** `L.pagesAr / ayatAr / daysAr / cardsAr / booksAr / khatmasAr / timesAr / rowAr`; remaining English texts translated.
- Rawatib open with a minute of grace; turning the phone no longer redraws every widget.
- Checked: type check against the Android libraries (Drive, media3 and a few others were not available), 33 unit tests. No Android build or phone run here.

# Booky 1.64.0 — Rawatib by prayer time, past days, calendar

- **`SunnahStore.setTicked`** is the one gate (returns false): a group opens at the adhan of its prayer; today and six days back can be changed. Page, Home card and widgets all use it.
- **Page.** Locked rows show a lock and the time, and open by themselves. Week dots open a day; "Fill the whole day" for past days; toast when a day is full.
- **`azkar/SunnahCalendar.kt`** (new): month view over the 60 days kept.
- Widgets show a lock on a group not yet open. The Azkar page no longer says "of 12" on a Friday.
- No Android build or phone run here.

# Booky 1.63.0 — auto scroll, night azkar

- **`quran/QuranAutoScroll.kt`** (new, with `ic_q_autoscroll`): top-bar button and menu item in the reader. Choreographer glide, 10 speeds (seconds per screen), stop at end of surah / juz / 5-30 minutes, volume keys (not while a recitation plays). In page mode the pager turns vertical without snapping while it runs and is restored afterwards.
- **`assets/azkar/night.json`** + section `night`: 14 cards from the night-prayer PDF. Page 14 of the PDF names الناس for the third witr rak'ah; the card says الإخلاص, as page 17 and its hadith do. A footnote about Ibn Hajar was left out. The travel PDF was already fully in `travel.json`.
- **`Themes.badge`**: large icon in the theme colour on every notification (the small app icon is fixed at install).
- **`L.minutesAr`**: "٥ دقائق", not "٥ دقيقة".
- No Android build or phone run here.

# Booky 1.62.0 — a new theme every day

- **`ui/base/ThemeRotation.kt`** (pure, tested): every theme has one day before any repeats, never two days in a row, same answer on every phone with the same list.
- **`ui/base/DailyTheme.kt`.** On by default. The day starts at Fajr. Special looks (accent and pattern too): Eid al-Fitr, Eid al-Adha, National Day (UAE time zone), Ramadan, Friday. Morning note at sunrise (`PrayerEvent.THEME_NOTE`).
- **One source.** Ask `Themes.active / accent / pattern`, never `prefs.accentColor` or `ReaderPrefs.pattern`, to draw anything.
- Widgets are redrawn and the launcher icon follows at Fajr. Notifications carry the theme colour (the Quran player keeps the system's media look).
- Appearance sheet: switch, special days, morning note, themes in turn. Tapping a theme keeps it and turns the daily change off.
- No Android build or phone run here.

# Booky 1.61.0 — silent only during prayer

- **The fault.** Booky never silenced for Duha, but the end of a silent time could be lost (a delayed alarm in Doze, or settings changed in the window) and the phone stayed quiet until the next prayer's end. On Android 15+ restoring a saved filter other than ALL also switched Booky's own silent rule on again.
- **`prayer/Silence.kt`.** `window()` says when; `reconcile()` gives the sound back whenever no window runs (every alarm event and every `schedule()`); the end has its own alarm-clock alarm (`SilenceReceiver`), so it shows the alarm icon while the phone is silent. Android 15+ releases with ALL only, and clears a left-over rule once. A change the person made meanwhile is kept.
- **New.** "Sound on" notification while silent, vibrate instead of Do Not Disturb (`silentVibrate`, needs no access), Jumu'ah silent length after the khutbah (`fridaySilentAfter`, default 30).
- Checked: type check with stand-ins, new unit test. No Android build or phone run here.

# Booky 1.60.0 — the icon matches the theme, small additions

- 1.59.0 was built by GitHub (build 5083).
- **Icon.** It followed only the day theme, ignored dark mode and the accent, waited 1.5 seconds (closing the app from the recent apps in that time lost the change) and used other colours than the prayer card. Now 20 themes x day and night x 11 accents = 440 icons, made by `tools/make_icons.py` into `app/libs/booky-icons.aar`; the script also writes the aliases of the manifest. `AppIcon.sync` runs when the app is left (`onUserLeaveHint`, not when the phone is locked), when the phone turns dark or light, and at every prayer event.
- **Home.** `cardFast` with `prayer/SunnahFast` (from Asr of the day before until Maghrib; none in Ramadan, on the Eids and on 11 to 13 Dhu al-Hijjah). `PrayerStore.fastCard` switches it off.
- **Reader.** `jump()` = `goTo()` with a "Back to page" button; use it for every jump the person asks for. The button of the page dialog and the hours are translated.
- **Quran.** `QuranStats.finishDay` / `forecast`, on the Quran page and in the khatma sheet.
- **Widgets.** "Another" in `DailyWidget` (counts for one day), the fast of the day in a tall `HijriWidget`.
- The 60 files `ic_app_*` are no longer used, see REMOVED-FILES.txt.
- Checked: type check with stand-ins, new unit tests, all icon references and aliases, icons drawn in a browser. No Android build here.

# Booky 1.59.0 — widgets, icon that follows the theme

- **Widget base.** `widget/WidgetFace.kt`: every widget is a `BookyWidget` whose companion is a `WidgetFace(class, design width, design height)` with `draw(ctx, box)`. One is drawn at a time (`WidgetKit.lock`), away from the main thread, each for its own size (`WidgetBox.zoom`); repeated requests are drawn once; a resize is drawn when it stops. An error leaves the last good picture. Receivers wait with `WidgetKit.whenDrawn`.
- **Sizes.** Lines that do not fit are hidden by height, never cut. `widget_prayer_tall` from 128 dp, shelf with 2 to 5 columns.
- **New.** `TasbihWidget` (prefs `tasbih`, in the backup), `HijriWidget`, `DailyWidget`, `QuranPlayerWidget` (drives `QuranPlaybackService` through a MediaController; `QuranAudio.skip`, `QuranChoices.audioReciter`).
- **Look.** `WidgetPrefs` (prefs `widgets`): `opacity`, and `ink` for the text when the background is more than 40% see-through. Settings > Widgets.
- **List of widgets.** Android 15+: the real picture (`setWidgetPreview`, when the app is left). Older: new preview layouts in the Booky colours (`wpv_*`), day and night, Arabic and English. All have labels.
- **Icon.** `ui/base/AppIcon.kt`: one `activity-alias` for each theme. The start screen's class is now `SignInActivity` (still in LoginActivity.kt); its old name is the alias of the Booky icon, so an icon on the home screen keeps working. It changes 1.5 seconds after the app is left.
- **Clear local progress** only showed a message before. It deletes the person's `reading_progress` rows, today's pages, streak and week, and forgets the time stamp of progress.json so the next sync reads it again.
- **Fixed.** The streak counted days in UTC (from 4:00 in the UAE) and never ended (`streakNow`); reading widgets kept yesterday's pages after midnight; sunrise was called the next prayer; an older streak of another phone could replace the one here.
- Checked: Kotlin type check with stand-ins for AndroidX and Google, the new unit tests, XML, line heights of every widget at seven sizes, previews and icons drawn in a browser. No Android build here.

# Booky 1.58.0 — Al-Kahf button, one Settings page, Quran page

- **Al-Kahf.** `KahfProgress` keeps marked Fridays (`fridays` in prefs `kahf`), not ayat; the mushaf no longer counts. Old data is converted by `tidy()`. Buttons: `btnFriday` on Home, an action in the Friday notification (`KahfTickReceiver.readIntent`), and the button the widget already had. The reminder is skipped once it is marked. `PrayerStore.kahfAgain`: second reminder 30 minutes after Asr (off by default).
- **Settings.** `SettingsActivity` = `SetSection`s (`SettingsModel.kt`), one open at a time, search over all rows, `SettingsActivity.open(ctx, section)`. `PrayerSettingsActivity` only leads there; its content is `prayer/PrayerSettings.kt`. Rows are asked again when a pop-up closes (`onWindowFocusChanged`).
- **Quran page.** `QuranHomeViews.kt` (`KhatmaRing`, `WeekBars`, `StarBadge`), `QuranChoices.kt` (reading, reciter, `QuranOrigin`). `QRow.meccan` and `QRow.here`. `FoldHeader` can be dragged itself. The surah banner in `MushafPageView` shows Meccan / Medinan and the number of ayat.
- Checked: Kotlin type check against the Android 37 classes with stand-ins for AndroidX and Google, the new unit tests, XML. No Android build here.

# Booky 1.57.0 — themes and look

- 1.56.0 was never built; this version contains it.
- **Themes.** Ten new palettes with day and night versions (`themes_palettes.xml`, between the `1.57` marks). `Themes.active(ctx)` is the theme on screen: `nightTheme` when the app is dark and one is chosen. `Themes.signature(ctx)` is everything a screen was built with; `BaseActivity` rebuilds a screen when it differs.
- **Accent colour.** `themes_accents.xml`, overlays `ThemeOverlay.Booky.Accent.*` over any theme (also in the widgets).
- **Corners.** XML cards read `?attr/kRadiusCard` / `kRadiusHero`; code cards go through `Corners.of` in `rounded()`. Do not write a fixed card radius.
- **Pattern.** `Backdrop` (stars, lattice, dots) behind the pages, through `pageFill` and `Gradients.apply`.
- **Appearance sheet.** Three parts with drawn previews (`ThemePreview`). It reopens after a choice; `ThemeFade` fades the old screen out.
- **PDF paper.** New `ReadingTheme` colours; a light paper now tints the page itself (`ScanFilter.Spec.tint`). Sepia used to colour only the area around the page.
- **Library.** Cover size: 2, 3 or 4 in a row. **Bottom bar.** The mark springs in.
- Checked: contrast of every palette and accent, XML, and a Kotlin type check with stand-ins for the AndroidX and Google classes. No Android build here.

# Booky 1.56.0 — Booky for other people, book setup steps, sharing

- **Drive permission.** New sign-ins ask only for `drive.file` (`DriveAccess.FILE`: files Booky made). Google has no user cap or warning for it. Full access is optional (Set up my books > My PDFs are already in Google Drive); phones that already have it keep it. `LibraryHiddenException`: a library exists but its folder was made by hand, so the login page offers full access.
- **Live sync address.** Firebase moved from `kitaab/<typed name>` to `booky/<64 random hex digits>` (`SyncKey`, kept in the person's Drive folder as `sync.key`). Two people with the same name used to share one node, and their Quran data would have merged. Phones on 1.55 or older do not get live sync from 1.56 phones; Drive sync still works between them.
- **Database rules.** `setup/firebase/*`, applied by the wizard: option 6, Lock the sync database.
- **Guest.** Owner name `PreferenceManager.GUEST`; books get ids `local-*` (`LocalBooks`). Connecting Drive moves the rows to the person, uploads each PDF and then changes its id everywhere (`adopt`). Sync queries skip `local-%`.
- **Set up my books.** `ui/setup/BookSetupActivity`: where, add, page direction, done. Shown once to a new person; also in Settings, in + and on the empty Library.
- **Sharing.** `share/`: `ShareBook` (PDF, link, stop link, progress picture), `ShareCards` (pictures; a quote is cut out of the page), `InviteActivity` (QR through zxing core 3.5.4). `BookImport.fromDriveLink` gets a public file without an account.
- **Fixed.** The Drive list stopped at 100 books. Switch user kept the old Google account. Two people taking turns on a phone would have mixed their Quran data (`QuranStore.park/unpark`).
- Checked: Kotlin type check with stand-ins for the AndroidX, Google and Firebase classes; link, file name and database update logic was run. No Android build here, nothing seen on a phone.

# Booky 1.55.0 — new Home, Friday Rawatib, iqama follow-up off, worship backup

- **Friday.** `SunnahStore.units(day)` / `goal(day)`: on a Friday (Friday mode on) the four before Dhuhr are gone and the two after are "after Jumu'ah"; the goal is 8. Page, Home, both widgets (four pills), reminders, streak and week dots all read it. The book's own card text is unchanged.
- **Iqama follow-up.** `iqamaCountdown` and `iqamaAlert` are off by default. Home, the prayer page and its rows now follow the setting too (`PrayerCountdown.waiting`). A phone where the switch was changed by hand keeps its choice.
- **Home.** `DayPathView` (five prayers on the sun's path, sun or moon where the day is), `RingChip` (progress ring round an icon), headings Now / Your day / Continue, cards `cardRawatib` (`SunnahStore.due`, tick from Home), `cardFriday` (Al-Kahf, Thursday 18:00 to the end of Friday), `cardAyah`.
- **Backup.** `WorshipBackup`: azkar, azkar reminders, Rawatib, Al-Kahf and prayer preferences. Restore only adds.
- **Fixed.** Reminders for the sunnah after a prayer came during it (Maghrib + 10 min) or before it (Isha + 10 min), and on Friday around the khutbah: now 12 min after the iqama, 32 after the khutbah. Widgets kept yesterday's ticks after midnight (event NEW_DAY). A book opened from a widget opened again after a theme change or rotation; a book not on the phone now says so. The prayer page stayed on yesterday after midnight. The English greeting had an Arabic comma.
- Checked: type check against the Android 15 API for changes (AndroidX libraries not available), and the Friday, reminder and backup logic was run. No Android build here.

# Booky 1.54.0 — 4×1 Sunnah widget, Duha, Friday widget, widget font

- **Sunnah widgets.** Both are 4×1 now. A widget already on the home screen keeps its old size until it is resized or added again.
- **Duha.** `prayer/Duha` (sunrise + 15 min to Dhuhr − 10 min, both adjustable). Card on Home between sunrise and the end, card on the prayer page, countdown in the next-prayer widgets, events DUHA_START/SOON/END. Start notification on by default, "before it ends" off.
- **Friday widget.** `widget/FridayWidget` + `quran/KahfProgress`: ayat of Al-Kahf shown in the mushaf from Thursday 18:00 to the end of Friday, a "Mark read" tick, khutbah time.
- **Widget text.** `widget/WidgetText` draws every text in Cairo as a picture, numbers always 0-9. Live countdowns stay Android's own (phone font, phone digits). Ayah end rings keep the mushaf's digits.
- Kotlin syntax and XML parsing checked only. No Android build here.

# Booky 1.53.0 — Arabic digits, one font, verse tap, error log, new icon

- **Digits.** `L.t` turns digits in Arabic strings into ٠-٩ (format specifiers kept); `L.n` for text built elsewhere (widgets, notifications, clocks). In the app, `res/font/booky_ui_ar` (Cairo with 0-9 and % mapped to the Arabic glyphs) covers everything else. Countdowns drawn by Android (`Chronometer`) follow the phone's language.
- **One font.** The font choices in the reader and azkar menus are removed; line spacing stays. Ayat keep the mushaf font. Widgets and notifications use the phone's font (Android does not load app fonts there).
- **Quran page.** The card folds with the finger (`ui/base/FoldColumn`) in place of the hide/show on scroll that made it flicker.
- **Tafsir.** `withoutOpeningAyah` also drops an opening quotation of a group of ayat that holds the current one. Tested on all ayat with built-up group quotations, not on the downloaded database.
- **Verse tap.** `quran/VerseTap`: ﴿…﴾ in azkar notes, hadith and footnotes opens the mushaf; a card whose big text is a verse has an "open in the Quran" line.
- **Error log.** `utils/ErrorLog` keeps crashes in the app's files; Settings shares or clears them.
- **Icon.** Mihrab with an open book, with a monochrome layer for themed icons.
- Not built or run here.

# Booky 1.52.0 — Quran page, one ayah frame, ayah not repeated in the tafsir

- **Quran page.** Search is an icon that opens into a field (results while typing); one khatma card with today's wird bar and "continue reading"; the list sits in one rounded, shadowed frame (flat `QRowAdapter`, number badge); the card hides while the list is scrolled down.
- **Home.** The Quran card opens the khatma mark (`openMark`) and names it. Card titles may take two lines, the book title three.
- **Ayah frame.** `quran/AyahCard` is used in the tafsir page, the reader's tafsir sheet, search results, notes and the Quran cards of azkar and duaa.
- **Tafsir.** `TafsirText.withoutOpeningAyah` (applied in `TafsirDb.text`, so the page, listening, copy and share agree) drops whole-ayah quotations a commentary starts with. Quotations of a part or of a group of ayat stay. Checked against all 6236 ayat in plain spelling.

# Booky 1.51.0 — calm look, bottom bar, tafsir with the screen locked, widgets

- **Look.** Font `res/font/booky_ui` (Cairo, OFL; tighter lines, equal-width Arabic digits through `tnum`) put on by `ThemeOverlay.Booky.Font` in `Themes.apply`, so pop-ups have it too; `TextStyle.face(ctx, bold)` for text drawn or set in code. Only the phone's own font is ever replaced: Quran and azkar fonts keep theirs. `ReaderPrefs.moveToCalmLook()` runs once: gradients off, Cairo on; both can be changed again.
- **Bottom bar.** `MainBar` on Home, Quran, Prayer, Library. Home stays at the bottom of the stack; the other three replace each other. Hidden while the keyboard is open.
- **Home.** `cardToday` is always the next prayer (or the iqama / khutbah); `cardNow` offers the azkar of the hour; the Quran, Prayer and Library tiles are gone (they are in the bar).
- **Listening.** `TafsirListen` (the reading itself, no activity) + `TafsirListenService` (media notification, lock screen, headset buttons). The page follows it. A call or the adhan interrupts it and it goes on afterwards; a recitation ends its turn. Fifteen minutes on pause end it.
- **Widgets.** `BookyWidget` (redraw on resize), `WidgetPictures` (ayah in the Quran font, covers of one size), one RemoteViews copy per widget. Sunnah: `wsuDone` / `wsmDone` when all twelve are ticked, "Edit" brings the pills back.
- **Ayah ring.** The Indo-Pak font has no Arabic digits, so its ring was empty: `QuranFonts.marks` / `markFace` draw the ayah signs with Amiri Quran there. All five fonts were checked by drawing 5, 47 and 285.
- Checked with the Kotlin compiler for syntax and references inside the app. No Android build here.

# Booky 1.50.0 — tafsir search, listening and sliding, Friday mode, iqama on the widgets

- **Slide between books.** `SwipeScrollView`: the page follows the finger; finger to the right = next tab (tabs run right to left). Taken over only by a clearly sideways movement, so scrolling and text selection stay.
- **Search.** `TafsirSearchActivity` + `TafsirFold` (one pass, skips the editors' notes) + `TafsirDb.scan`. No index and no extra storage. First 300 results; ayat explained together are listed once. Opening a result marks the words.
- **Listening.** `TafsirVoice` over the existing `VoiceReader` (new `language` parameter: ar, en, bn). Marks the sentence, goes on to the next ayah with its own text, stops other sound (audio focus), pauses when the app leaves the screen.
- **Friday mode** (`PrayerStore`: `fridayMode`, `jumuahMinute`, `kahfMinute`, `wait(day, prayer)`, `name(prayer, date)`). Always use `wait` and `name` instead of `iqama` and `label` for a real day. Khutbah: 12:45 for Asia/Dubai (Awqaf, all UAE mosques since 2 January 2026), elsewhere the Dhuhr iqama. The phone stays silent until 30 minutes after the khutbah begins. Event KAHF=14 opens Al-Kahf (ayah index 2140).
- **Widgets.** `PrayerCountdown.waiting` in the three prayer widgets. The IQAMA event is now always scheduled, so the widgets return to the next prayer.
- Checked with the Kotlin compiler for syntax and references inside the app; search folding and sentence cutting were run on samples. No Android build here.

# Booky 1.49.0 — one prayer notification, tafsir in the author's words

- **One notification after the adhan.** With an iqama countdown, `PrayerScheduler.fire` posts only the countdown (`PrayerCountdown.iqamaFor` decides). Adhan mode: the player service uses that card (id `IQAMA_ID`) as its own notification with a stop button, then detaches it. Tone mode: the card itself is the alert, on the alert channel (`iqamaAlertChannel`). The "in 10 minutes" reminder is removed too. Without a countdown nothing changes.
- **Tafsir text** (`TafsirText.clean`, applied when reading, no new download). The database marks editors' notes as `¬note¥`; the old code dropped only `¥`, so the notes ran into the text. Counted over all rows: Ibn Kathir 33,534 notes, al-Tabari 68,784 and 94,696 `<br>`, al-Baghawi 7,998, al-Sa'di 2,994, reasons of revelation 325. Broken notes are handled one by one. Editors' square brackets are dropped but the words in them stay (author's text from another manuscript); verse references such as [البقرة: 23] stay. al-Sa'di: the editor's line "لم يفسرها الشيخ" is removed (about 120 ayat), and the page says there is no text.
- **Tafsir page.** Verses coloured, stressed words bold, text size, copy, share, surah then ayah picker, scroll to the top, chosen source kept in view.
- Checked with the Kotlin compiler for syntax and references inside the app; `TafsirText` was run on samples. No Android build here.

# Booky 1.48.0 — iqama countdown redone, «لا» stop mark, footnote stars, new prayer page

- **Iqama countdown** (`PrayerCountdown`). `iqamaNow(st, now)` is the single source for the notification, Home and the prayer page. Two looks (`PrayerStore.iqamaStyle`): card (`notif_iqama`, `notif_iqama_big`, bar `drawable/notif_iqama_bar`) and the system live update. The digits are ticked by the system; the bar is redrawn once a minute by `IqamaReceiver.TICK` (`setExact` RTC without wake-up, so nothing runs while the screen is off). Hide/swipe = `iqamaHidden` for that prayer only. `PrayerScheduler.schedule` calls `refreshIqama`, so it survives a restart.
- **At the iqama.** New event `PrayerEvent.IQAMA` (13) -> `iqamaCame`: soft vibration with `USAGE_ALARM` (felt on silent / Do Not Disturb) and "Iqama now" for 5 minutes. Setting `iqamaAlert`, on by default.
- **Prayer page.** `PrayerRing` replaces the hero texts and the bar; iqama time under each prayer.
- **Home.** Today card: `tvTodayBig` digits, mode "iqama", Hijri date in the label; tiles 132dp instead of 168dp; Sunnah and Duaa tiles animate like the others.
- **«لا» stop mark.** `assets/quran/waqf_la.txt`, 67 places. Source: a first-edition Madani text (npm `holy-quran`, 68 marks in 64 ayat), checked against the list on mtafsir.net thread 33221 (58 ayat agree) and, for the 6 others, against the Quran.com Uthmani text (all confirmed). The list's 7:135 is a slip for 7:35. 74:31 "ملائكة" keeps the ۖ of the newer print. Switch `QuranWaqf.la`.
- **Footnote stars.** `AzkarNotes`: "(1)" in the JSON is drawn as a small raised "*", "(2)" as "**"... The JSON files are unchanged. Copying the dua alone, sharing, search and reminders drop the mark.
- Prayer notifications use Arabic digits when the app is in Arabic.
- Kotlin syntax and references inside the app were checked with the Kotlin 2.0.21 compiler; no Android build or phone run here.

# Booky 1.47.0 — accurate khatma %, sajda line, real iqama countdown

- **Khatma percent by pages.** `Khatma.percent()` was `(pos - startG) / (TOTAL - startG)` in AYAT, which understates the reading (page 379 of 604 showed 51%). Now `QuranIndex.pageFraction(g)` (set from `meta.txt` page starts when the index loads, `QuranIndex.pageTable`) gives the position in printed pages, so percent = pages read / pages of the plan (rounded, 99 max until the khitma is finished). `Khatma.pagesLeft()` is new and shown in the khatma sheet and the lock-screen/home widget label. Widget, reader toast, Quran home and stats all read `percent()`, so they agree.
- **Sajda line.** New `QuranSajda` (15 ayat -> word range). `MushafSource.sajdaWords(g)`; `MushafPageView.onDraw` draws a line above those words (per line, accent colour) next to the existing ۩ cell. Not for other readings (their font already carries the sign). List mode is unchanged.
- **Iqama countdown.** `PrayerCountdown` uses channel `prayer_countdown2` at IMPORTANCE_DEFAULT (no sound/vibration/pop-up) because LOW channels are "silent" and phones can hide them from the lock screen; the old channel is deleted. The iqama notification is ongoing + `setTimeoutAfter`. Android 16 (SDK 36+): `android.requestPromotedOngoing` extra (live update, manifest permission `POST_PROMOTED_NOTIFICATIONS`). Older: `DecoratedCustomViewStyle` with `layout/notif_iqama.xml` whose `Chronometer` (count-down) is ticked by the system.
- Not compiled or run here.

# Booky 1.46.0 — stop marks, Quran background, iqama notification only after the adhan

- **Iqama notification.** `PrayerCountdown.iqama(ctx, prayer, at)` is called from `PrayerScheduler.fire` at every TIME event: a silent chronometer notification (id `IQAMA_ID` 7191) counting down to `at + iqama gap`, with `setTimeoutAfter` so it removes itself at the iqama; nothing is shown at other times. Setting `PrayerStore.iqamaCountdown` (on by default). The always-on next-prayer notification (`lockCountdown`, off by default) no longer shows the iqama. One channel `prayer_countdown` for both.
- **Stop marks.** The bundled Hafs text has none. New asset `quran/waqf.txt` (4,272 lines `ayah word sign`, from the Tanzil Uthmani text with pause marks, matched word by word to `quran.txt`; checked: removing the signs gives back `quran.txt` exactly). `QuranWaqf.build` appends each sign to the end of its word with no space, so word counts, `pages.txt` layout, audio timings, memorisation and search highlight are unchanged. `QuranData.ayat` returns the marked list when `QuranWaqf.enabled` (on by default, not for the Indo-Pak font), `plain` keeps the original. Reader menu > Stop marks: show/hide, colour the marks (list view only: `QuranWaqf.colorMarks` colours the sign with the letter it sits on so the font keeps its position), legend of the signs. The sign ۙ (لا) is not in the source text and is not shown.
- **Quran background.** `QuranBackground` + `QuranThemes.reader(ctx)`: the reader (only) can use a colour of its own: nine presets, any hex colour, a lighter/darker slider (`bg_tint`), text colours that follow the background (`bg_auto`). `QTheme.custom` makes `pageFill` and the reader draw a plain colour instead of the theme gradient. Reader menu > Quran background; "App theme" returns to the app theme.
- Not compiled or run here.

