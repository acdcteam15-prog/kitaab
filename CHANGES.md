# Booky 1.43.0 — tone on a silent phone, slim Rawatib widget, quieter sync log

- **Silent phone (test heard nothing).** On the phone's silent switch the system mutes a notification's own sound even when the channel uses `USAGE_ALARM`; only the adhan (a `MediaPlayer` on the alarm stream) was heard. The "loud" twin channels (`_a`) are gone: with "also on silent" on, `PrayerTones.ensureChannel(..., loud = true)` returns one silent channel (`PrayerTones.ALARM_CH`, vibration only) and `PrayerScheduler.notify` plays the tone itself with `PrayerTones.playAlarm` (`USAGE_ALARM`, transient-may-duck focus, a zero alarm volume is lifted to half for the tone and put back, 8 s cut-off, wake lock). Callers pass `tone` (alert tone by default, `preTone` for reminders and azkar, the alert's own tone for azkar alerts). `PrayerReceiver` keeps its `goAsync` alive until the tone ends (`PrayerTones.whenIdle`). Old `_a` channels are removed by `cleanChannels`.
- **Slim widget.** `SunnahMiniWidget` (4x1, ids `wsm*`, `widget_sunnah_mini*.xml`, `widget_sunnah_mini_info.xml`): five pills, tap = same `SunnahTickReceiver`; `SunnahWidget.refresh` redraws both widgets.
- **«متبقي».** The `wpLeft` / `wnLeft` texts were removed from `widget_prayer*` and `widget_next_prayer*` (layouts, previews and code).
- **Settings.** The search box and `filterSettings` were removed from `SettingsActivity`.
- **Sync log (screenshots).** `UnknownHostException: www.googleapis.com` (DNS fails on a "validated" mobile network, then startup, back-online, home-resume and the workers each logged one), `SocketTimeoutException` (default 20 s read timeout) and `cg1: Job was cancelled` (a `CancellationException` caught by `catch (e: Exception)`, logged as a failure and, in the workers, turned into a retry). Now: `ProgressRepository.syncNow` rethrows `CancellationException` without a log line, and connection trouble (`isTransientNetwork`: unknown host, timeout, connect/socket/TLS drop) is logged as a neutral «بانتظار الإنترنت» line at most once per 30 minutes, then rethrown so the workers still retry; `SyncWorker`, `SyncPullWorker` and `KitaabApplication.requestSync` rethrow cancellation; `DriveStore.driveService` uses a 30 s connect / 90 s read timeout.
- Not compiled or run here.

# Booky 1.42.0 — khatma wird fix, rearrangeable Sunnah chapters, Rawatib tick widget

- **Khatma wird.** `Khatma.remainingToday` compared the overall position with "where the plan says you should be today" (`targetEnd`), so a person ahead of the plan (mark at 45% on day 8 of 40) saw «✅ أتممت ورد اليوم» and «أنت على الخطة اليوم» with 0 ayat read today. New `Khatma.wirdToday(today, readToday)` = what was left when today began (`pos - readToday`) spread over the days left (today included), fixed for the whole day; `remainingToday(today, readToday)` = wird minus read today, so it is 0 only after the wird is really read. Callers updated: `QuranKhatma`, `QuranStats.motivation`, `QuranHomeActivity`, `HomeActivity`. `targetEnd` stays (tests). Tests: `beingAheadOfThePlanDoesNotMarkTodaysWirdDone`; the two old tests use the new signature.
- **Rearrange.** New `azkar/ReorderGrid.kt`: two tiles to a row, long-press a tile and drag (the others slide aside, the page scrolls near its edges, `onOrder(ids)` on release). `SunnahStore.chapterOrder / orderedChapters()` keep the person's order (the book's own order stays in `chapters()`, which reminders and notification ids use). «Back to the book's order» appears when an order is saved. A new chapter goes to the end.
- **Widget.** `widget/SunnahWidget.kt` (4x2): five pills (name + ○/✓), tap = `SunnahTickReceiver` toggles today's tick in `SunnahStore` and redraws; header line = title, rak'ahs of 12, seven dots, 🔥 streak; a progress bar; tap elsewhere opens the Sunnah page. Redrawn with the prayer widgets (`WidgetKit.refreshPrayerWidgets`, so also on theme change and at every prayer time), when a group is ticked on the page, and every 30 min (`updatePeriodMillis`) so it rolls over at midnight. Layout `widget_sunnah.xml` + `widget_sunnah_preview.xml` (same ids, no plain View), `widget_dot.xml`, `bg_widget_cell_soft.xml`, `widget_sunnah_info.xml`, strings `widget_sunnah_*`, manifest receivers.
- Not compiled or run here.

# Booky 1.41.0 — prayer alerts on a silent phone; UAE times equal the official table

- **Silent phone.** Prayer alerts were notification-volume sounds, muted by the phone's silent mode (only the adhan used the alarm stream). New `PrayerStore.loudLevel` (`LOUD_PRAYER` default, `LOUD_ALL`, `LOUD_OFF`): the short tone at prayer time, the reminder before a prayer, suhoor and imsak use a "loud" twin of each tone channel (`PrayerTones.channelId(key, loud)`, suffix `_a`, `USAGE_ALARM`; a channel's sound usage cannot change after creation, hence the twin) and the notification category becomes `ALARM`, which also passes "alarms only" Do Not Disturb. `LOUD_ALL` adds the azkar and Sunnah reminders (an azkar reminder set to quiet stays quiet). `PrayerScheduler`: `alertChannel` / `reminderChannel` (loud) and `preChannel` (azkar, loud only for `LOUD_ALL`), `notify(..., loud)`, `alarmMuted`, `showAlarmVolume`, `testAlert`.
- **Adhan.** `PrayerAdhanService.setAlarmVolume` (`PrayerStore.adhanVolume`, 0 = phone's own alarm volume, lifted to half if it is zero; other values = that share of the maximum; the old volume is restored in `release`) and `takeFocus` (transient audio focus: other apps' media pauses).
- **UAE time difference.** The official timetable is printed per city, but Booky calculated for the exact GPS fix; a fix about 20 km east of Abu Dhabi's centre read one minute early (Fajr of 13 Dec: 05:34 against the official 05:35). `PrayerCities.officialRef` (a listed UAE city within 45 km) and `PrayerStore.calcPoint / officialCity`: with the UAE method and `officialRef` on (default) `setup()` uses the city's point. Qibla still uses the real position. The prayer screen says which city the times are for. New test `aGpsFixInsideTheUaeUsesTheOfficialCityPoint` (13 Dec 2026 table).
- **Settings.** «Sound on a silent phone» group (alerts when silent, adhan volume, alarm volume slider, test tone) and «Official reference point (UAE)» in Calculation. The prayer screen warns when the alarm volume is zero.
- If you had used «Match an official timetable» to correct the GPS offset, press it once more (the snap now does that job).
- Not compiled or run here.

# Booky 1.40.3 — reader no longer drifts; hear tones and adhan when choosing

- **Reader.** `QuranReaderActivity`: when the MediaController connected, `syncFromPlayer(c.currentMediaItem)` took the last-played (paused) ayah (e.g. An-Nahl 49) as "the reciter" and, with `lastUserScroll = 0`, the follow-the-reciter code scrolled there (`smoothScrollToPosition` over hundreds of pages, seen as a steady auto-scroll in the screen recording) right after the jump to the saved place. `syncFromPlayer` has a `follow` parameter; the first sync on connect passes `false`. Following still works for transitions while playing.
- **Preview.** `PrayerTones.preview` now uses the media stream (a tone preview was silent when the phone's notification sounds were muted). New `PrayerAdhans.previewChosen(ctx, prayer, store)` plays the first 9 s of the adhan set for that prayer (Fajr file, general file or default). Choosing Adhan / Short tone in `PrayerActivity.chooseMode` and `PrayerSettingsActivity.chooseMode` plays it at once; `PrayerActivity.onPause` stops previews.
- Not compiled or run here.

# Booky 1.40.2 — search dots, widget book tap, prayer widgets

- **Search dots.** `QuranHomeActivity.runSearch` showed the raw verse, so the King Fahd fonts drew U+06DF as a dotted ring with a black dot (e.g. «استقاموا●»). The text now goes through `QuranFonts.fix` (same length, so the highlight ranges are unchanged), as the reader's search already did.
- **Shelf widget.** Each cover now sends `HomeActivity.EXTRA_OPEN_BOOK_ID` (new). `HomeActivity` keeps `pendingOpenBookId`, handled in `tryOpenLast` after the books load and in `onNewIntent` (which now also calls `setIntent`). Before, the tap only opened Home.
- **Next-prayer widget (small).** `widget_next_prayer.xml`: five rows with weights; every text uses `autoSizeTextType="uniform"`, so the countdown (the largest), the name, the time and the labels shrink instead of being cut. New `wnLeft` label «متبقي» under the countdown.
- **Prayer-times widget (wide).** `widget_prayer.xml` redrawn: left block = name, big countdown, «متبقي»; five pills, each with the name (13sp) and the time (17sp bold, both auto-sized) in two views (`wp1`…`wp5`, `wp1t`…`wp5t`, pill `wpc1`…`wpc5`). New `bg_widget_cell.xml`. On Android 12+ the pills are tinted with the theme (soft) and the next prayer is filled with the accent colour with dark or white text by contrast; older versions keep the gold chip. Previews updated.
- Not compiled or run here.

# Booky 1.40.1 — security hardening

- `AndroidManifest.xml`: `allowBackup="false"` (no `adb backup` / cloud auto-backup of private app data).
- `.gitignore`: `*.log` and `firebase-debug.log` (the setup wizard's Firebase log had been committed; it shows the signed-in Google account email and local paths). Also delete `firebase-debug.log` from your project folder.
- The same two changes are in GitHub pull request kitaab#17.

# Booky 1.40.0 — widgets follow the app theme; GitHub Actions storage

- **Widgets.** New `widget/WidgetTheme.kt`: builds a context with the app's colour theme and its light / dark choice (Settings > Appearance, not only the phone's), draws the same card gradient as the in-app cards (flat when gradients are off) at each widget's own size into a new `wBg` ImageView, and colours the texts by role (primary / secondary / accent) from `kTextPrimary`, `kTextSecondary`, `kAccent` / `kAccentDark` with a contrast check against the card, so text is dark on light themes and light on dark ones. All nine layouts are now a `FrameLayout` (same root id) holding `wBg` and the old content. Progress bars and the next-prayer pill follow the accent on Android 12+; older versions keep the gold from the layout. `WidgetTheme.refreshAll` runs when the theme, gradient or appearance changes and when the phone switches light / dark (`KitaabApplication.onConfigurationChanged`). Picker previews are unchanged.
- **Actions storage.** `build.yml`: the debug APK is uploaded only on a manual run, kept 1 day; test reports 1 day. `release.yml`: artifacts kept 1 day (the APKs people download live in the Release, which does not count). New `cleanup.yml`: every Sunday deletes artifacts older than 1 day and finished runs older than 7 days (also runnable by hand).
- Not compiled or run here.

# Booky 1.39.1 — after-salah cleanup

- `s_after_salah.json`: cards 16–19 (the fruits-of-the-sunnah lines) removed; the list now has 15 cards and ends with the "500 trees in Paradise" card.
- `sleep.json`: a copy of that card added as the last card of أذكار النوم (20 cards).

# Booky 1.39.0 — one simple card on the Library screen

- **Library.** `activity_library.xml`: the hero card, the sync and streak pills, the three shortcut chips and the separate "this week" card are replaced by ONE card (`cardWeeklySummary`): the reading line («N قيد القراءة • N منتهية • 🔥 streak») with the daily goal ring (tap to change goal), the three week numbers (shown only when there is activity) and the sync line (shown only when changes or uploads are waiting).
- **Menu.** «إحصاءات القراءة» and «أرففي» are now items in the library's top menu (`menu_library.xml`, strings `ui_lib_stats`, `ui_lib_shelves`); Finished keeps its trophy button.
- `LibraryActivity.kt`, `Motion.kt` (removed the chip press animation). Not compiled or run here.

# Booky 1.38.0 — equal home cards, prayer names, blue marks, hamza, full surahs, old tones removed

- **Home.** `activity_home.xml`: the four tall tiles and the two wide cards are now six identical tiles, two per row (Library, Quran / Azkar, Prayer / Daily Sunnah, Duaa), all `minHeight` 168dp, same corners, chip, title and up to three lines of text. Sunnah and Duaa subtitles were shortened (`HomeActivity.kt`) so they fit a half-width tile.
- **Prayer page.** The rows used `setPadding(14, 4, 4, 4)` in an RTL row, so the right (name) side had only 4dp. Now `setPaddingRelative(22, 4, 8, 4)`, the dividers and the midnight / last-third rows use 22dp on both sides.
- **Blue marks.** `s_iqama.json`: first card (the «السنن الأربعة الأولى … [٢٠]» card) removed. `s_mosque.json`: the line «قال الحافظ : أجمع أهل الفتوى…» removed from the Tahiyyat al-masjid card.
- **Sunnah after salah, number 8.** The card with the three surahs typed in one line is now three cards from the mushaf (`q` 112:1-4, 113:1-5, 114:1-6, basmala on), each with the same hadith lines. The list has 19 cards, not 17.
- **Hamza, ى/ي and ة/ه.** Every Arabic text of the app was checked word by word against the Quran, tafsir and the vocalised azkar texts. Fixed 75 words in the sunnah texts, mostly in `s_iqama.json`: الاذان→الأذان, الاقامة→الإقامة, الى→إلى, ان→أن, او→أو, اذا→إذا, اما→أما, الاصبعين→الإصبعين, الافصاح→الإفصاح, اثناء→أثناء, ياتي→يأتي, لاحد→لا حد, الا→إلا, بالالف→بالألف, الامور→الأمور, وإبعثه→وابعثه, إهدني→اهدني, إقض→اقض, ويجزء→ويجزئ, فأحرص يأخي→فاحرص يا أخي, أبوداود→أبو داود, شيئ→شيء, مافي→ما في, علي/إلي/صلي→على/إلى/صلى, حسنه/سيئه→حسنة/سيئة, خزيمه→خزيمة, وليله→وليلته, مأوي→مأوى, إتجاه→اتجاه, فابدءوا→فابدؤوا. Also الإثنين→الاثنين in two Kotlin files and the Arabic strings. Words that look wrong but are right were kept (الآكل, إلي = إليّ, تؤدى, ولاه, ونهي, the Quran spelling inside ﴿ ﴾).
- **Tones.** The eleven old tones (رنين هادئ … نقرة) are removed from `PrayerTones`; only «إشعار ١–٧» remain. A tone saved by an older version becomes «إشعار ١» (`PrayerTones.normalize`), default alert tone is n1, reminder tone n2. `prayer_chime.wav` and `tone_*.wav` are no longer used: delete them from `res/raw` (list in `REMOVED-FILES.txt`).
- Not compiled or run here (no Android SDK in this workspace).

# Booky 1.37.0 — gradient that differs per theme and shows everywhere

- **Why it looked the same.** The old gradient mixed only 7–15% of `kAccentDark` into the page and cards, and that colour is a warm amber/orange in almost every theme, so Ocean, Forest, Rose… all got the same faint beige. It also skipped list rows (RecyclerView), the header band, and any code-built card that used a flat `rounded(th.surface…)` fill.
- **New `Gradients.kt`.** Each theme key has a recipe (direction of page and cards, main colour, second colour, power) built from that theme's own `kBrand`, `kPrimaryLight`, `kPrimary` and `kAccent`, in light and dark. Page: three stops up to ~42% (light) / ~48% (dark) of the theme colour; cards and tiles: 22% from one corner and 11% of the second colour from the other; accent buttons and pills: lighter to deeper, shifted toward the second colour; header band (`kPrimary`) sweeps to `kPrimaryLight`.
- **Everywhere.** `rounded()` in `QuranUi.kt` now returns the theme gradient whenever it is asked for the theme's surface, background or card colour, so every code-built card, field and chip is covered at once (Settings, Stats, Notes, Azkar, Prayer, Quran, Memorize, sheets). XML screens: `Gradients.apply` now also walks into RecyclerView rows (Library lists) as they appear, and the header band. Quran reader: the page gradient is behind the mushaf and the status/navigation bars match it. Prayer status bar matches the page too.
- Settings: the option reads "Gradient" / "Flat colour" (Flat still switches all of it off).
- Not done: progress bars stay a flat accent colour (Material progress indicators only take one colour).
- Not compiled or run here (no Android SDK in this workspace).

# Booky 1.36.0 — own icon for every section, unified Home, Ibn Hajar sources kept

- **Icons.** 54 new outline icons (`ic_h_*` for Home, `ic_s_*` for sections, same thin-stroke style as the rest). Home: Quran = closed mushaf with a star, Azkar = prayer beads, Daily Sunnah = calendar with a check, Duaa = cupped hands (Library and Prayer keep the shelf and the mosque). `AzkarModel.kt`: all 52 sections now have a different icon that fits the topic (sunrise/sunset, moon with z, suitcase, scales, baby, shield, scroll, alarm, bed, door, drop, siwak, shoe, shirt, house, footsteps, minaret, rows, bowing/prostrating figures, counter, fork, glass, heart, hourglass, infinity, bulb, mimbar, flag, prayer rug, Kaaba, tawaf…). Before, 37 sunnah sections shared the open-book icon.
- **Home look.** The gradient of the four big tiles only covered the inner text box, so the shorter tile of each row ended with a white strip (Library and Azkar in the screenshot). The inner box now fills the card (`match_parent`), and the two wide cards have the same minimum height, so the six cards share gradient, corners, icon chip and spacing.
- **ابن حجر.** Only the mention is removed now, other sources are back: the footnote of «اللهم قنعني بما رزقتني» again names الحاكم, الذهبي and البيهقي (without ابن حجر) and `s_adhan.json` again says «رواه أبو داود وصححه ابن حبان». The two morning and two evening footnotes had only ابن حجر as source, so they stay removed.
- Not compiled or run here (no Android SDK in this workspace).

# Booky 1.35.0 — sentences that mention ابن حجر removed

- **Every sentence that mentions ابن حجر / ابن حجر العسقلاني / الحافظ ابن حجر is removed** (whole sentence, not just the name), found with a search of all azkar data that ignores diacritics: the source footnotes «ابن حجر العسقلاني – نتائج الأفكار» of 2 cards in `morning.json` and 2 in `evening.json` (with the «(1)» marks that pointed to them), the footnote of «اللهم قنعني بما رزقتني» in `dua_sunnah.json` (the whole footnote, with its mark), and the grading line «رواه أبو داود وحسنه الحافظ ابن حجر وصححه ابن حبان» in `s_adhan.json`. A search of the other data (Quran, tafsir, intros, app texts) found no mention. The hadith and dua texts themselves are untouched. Same rule as النووي: do not add him back in new material.
- Not compiled or run here (no Android SDK in this workspace).

# Booky 1.34.0 — font options for the azkar cards, "Features and enhancements" in Arabic and English

- **Font options for the azkar and duaa cards** (reader menu > Text font): Cairo (default), Scheherazade, Amiri, Uthmanic Hafs, Indopak and the phone's own font; each row is drawn in its own font and applies at once on the same card. **Text size** (reader menu): small, normal, large, extra large (a factor on every size of the card, the big text still shrinks to fit). Verses inside a card keep the Quran font chosen in the Quran tab. Saved in `azkar2` (`card_font`, `card_size`). New `azkar/AzkarFonts.kt`; `AzkarPage` takes its fonts and sizes from it; `SheetItem.font()` draws a sheet row in a font. The shared card picture uses the same choice.
- **The update screen is "Features and enhancements · المزايا والتحسينات"** and shows ONLY the latest release, an Arabic block then an English block (bullets). `RELEASE-NOTES.txt` is now rewritten for every release instead of growing (it had grown to all releases and was cut off at the bottom). Each line aligns by its own language (`activity_update.xml`).
- **Arabic notes survive the build**: `Setup-Kitaab.ps1` sends the note as `b64:` + base64 of the UTF-8 text and `release.yml` decodes it, so Arabic and line breaks are not damaged by the Windows command line.
- Not compiled or run here (no Android SDK in this workspace).

# Booky 1.33.0 — Duaa card on Home, copy by long press, azkar restart after the last card, card fixes

- **New Duaa card on Home** (under Daily Sunnah) opening `DuaaActivity`: Dua from the Sunnah, Dua from the Quran and Ruqya, with the favourites star. These three are moved out of the Azkar page (`AzkarSection.duaa = true`, the Supplications grid skips them); they still open in the same card reader and the Azkar search still finds them.
- **Long-press a card to copy** (azkar and duaa readers): hold any text of the card and a sheet offers "Copy the text" (the dua or dhikr only, verses as raw Uthmani text inside ﴿ ﴾ with the surah reference) or "Copy the whole card" (adds title, hadith boxes, footnotes). `AzkarCards.copyText`, `AzkarPage.build(onLongPress)`.
- **Azkar start again from the first card** once you have reached the last one: opening the same section again starts at card 1 (`startPos` and `onPause` in `AzkarReaderActivity`). Counts of the day are kept.
- **Garbled list fixed** (Dua from the Sunnah, "بعض الأوقات والأحوال والأماكن التي يستجاب فيها الدعاء"): its 20 lines were squeezed into the page height and each was clipped, so letters lost their dots and parts. Lists now keep each line's own height and scroll inside the card (also the lists of etiquette and obstacles of the duaa).
- **Quran cards trimmed** (your screenshots): Al-Qasas 22 now starts at «عسى ربي أن يهديني سواء السبيل» (lead-in removed); the travel dua shows Az-Zukhruf 13-14 from «سبحان الذي سخر لنا هذا…» (the part up to «وتقولوا» removed). The last card of Dua from the Quran (the hadith text of «اللهم آتنا في الدنيا حسنة…», crossed out) is removed; the verse itself is still there as Al-Baqarah 201. Dua from the Quran has 61 cards now.
- Not compiled or run here (no Android SDK in this workspace).

# Booky 1.32.0 — adhans and tones added, reminder sheet no longer flickers, Quran duaa trimmed

- **4 adhans and 7 notification tones added** (`res/raw/adhan_1..4.mp3`, `notif_1..7.mp3`, cover art stripped). The tones join the tone lists (prayer alert, reminders, every azkar reminder) as "Notification 1-7". The adhans are chosen in Prayer settings > Adhan for prayers / Fajr adhan: tap one to hear it, then Select. Your own file from the phone is still there as the last choice. When nothing is chosen the adhan service now plays Adhan 1 (before it played the alert tone); a deleted custom file falls back to Adhan 1, never to silence.
- **Flicker in the azkar reminder sheet fixed** (video 83640). Every row used to close the sheet and open an AlertDialog, and the sheet came back with a new animation, so two sheets slid over each other. Now `showQuranSheet` keeps ONE sheet per screen and swaps its content in place with a short fade (`QuranSheetHost`); Time, After which prayer, How long, Days and Tone are pages inside the same sheet (`showQuranChoices`), with a Back row. Days tick on tap and save at once (no Save button). The same is used for the choices of the prayer sheet (alert, reminder before, silence). The clock for "At a fixed time" stays a small dialog over the sheet.
- **Quran duaa cards trimmed** to the words of the dua (the marked words of your screenshots removed): Ta-Ha 25-28 (قال), Al-Kahf 10 (إذ أوى الفتية… فقالوا), Al-A'raf 155-156 (the final قال), Al-A'raf 23 (قالا), Al-Baqarah 201 (ومنهم من يقول), Al-Baqarah 126 (قال ومن كفر). Only the start word and length numbers in `dua_quran.json` changed, the verse text still comes from `quran.txt`.
- Not compiled or run here (no Android SDK in this workspace).

# Booky 1.31.0 — setup script starts the build by itself, verses use the Quran font, Arabic recheck

- **Setup-Kitaab.ps1**: when the automatic Firebase setup fails (for example `apps:list` error) and a usable `google-services.json` is already in the app folder, the script carries on with it and starts the build at once. It only asks "Try again with a different Google account or project?" when there is nothing to fall back on.
- **Quran verses everywhere look like the Quran tab**: every verse written inside normal azkar text (notes, hadith boxes, footnotes) is now the exact Uthmani mushaf text between ﴿ ﴾ (54 verses re-aligned word for word against `quran.txt`, including 112, 113, 114, 109, 2:255, 2:285, 3:190, 9:129, 13:28, 24:61 and others that were typed in plain spelling). New `quran/QuranSpans.kt` draws every ﴿…﴾ run with the Quran font chosen in the Quran tab and applies `QuranFonts.fix`; `AzkarPage.tv()` uses it for all text boxes.
- **Arabic recheck**: the same mistake as «الأيمن» was found in `s_sleep.json` (الشق / شقك / خده «الأمن» ×3) and fixed. «سنن الآذان» (آذان = ears) is now «سنن الأذان». «يحرّر هذا المساحة» is now «هذه المساحة». «ميغابايت» is «ميجابايت» everywhere.
- Not compiled or run here (no Android SDK in this workspace); data files were validated as JSON and every inline verse was checked against `quran.txt`.

# Booky 1.30.4 — Mushaf page number beside the surah name

- The page number is drawn in the header **right next to the surah name** (on its left side), in every mode. It is no longer in the middle of the header (behind a camera cut-out) and no longer at the foot of the page in full screen (`MushafPageView.onDraw`). The Juz stays on the left.
- Not compiled or run here.

# Booky 1.30.3 — black dots in the Quran, النووي removed, typo fixed

- **Black dots in the Quran (Uthmanic Hafs font)**: the font draws the small low meem (U+06ED, the iqlab sign after a kasratan, as in 25:12 "مكانٍ بعيد", 24:60 and 97 other places) as a big dotted ring with a black dot. The display text now uses the font's own kasra + U+06E2 shape instead (same length, display only; stored text, search, copy and share unchanged), in `QuranFonts.fix`. Checked by shaping the font with HarfBuzz: the ring is gone. The Tajweed and other fonts already drew this sign correctly.
- **Everything that mentioned النووي is removed** from the azkar data: footnotes, quoted sentences, "قال النووي" notes and references (evening, travel, newborn, ruqya, dua_sunnah, s_sleep, s_wake, s_home, s_clothes, s_mosque, s_people, s_dhikr, s_after_salah). Only the sentence or clause with his name was removed; the hadith texts and the other sources stay. One card that was only his note ("يستحب أن يقول بسم الله" in the home chapter) was removed.
- **Typo** in "سنن اللباس": "ثم الأمن" is now "ثم الأيمن".
- Not compiled or run here.

# Booky 1.30.2 — Settings icon in light mode; Duaa and Ruqya completed from the book

- **Settings icon on Home in light mode** was white on a light page. The Home toolbar sits on the page, so its icons now use the page text colour (`kTextPrimary`): menu item tint in `menu_home.xml`, a new `ToolbarThemeOnPage` overlay on the Home app bar (`themes.xml`, `activity_home.xml`) and the title colour. Other screens have a coloured toolbar and keep white icons.
- **Duaa and Ruqya compared with the book "الدعاء ويليه العلاج بالرقى من الكتاب والسنة" (all 158 pages) and everything missing was added**, in the same style as Azkar (source footnotes under each text, and Quran verses as `q` cards that show the app's own mushaf text and the "[سورة: n]" reference):
  - **Duaa from the Quran** (`dua_quran.json`): 20 missing verses as `q` cards in book order (1:1-7, 2:128, 2:285 end, 3:8, 3:191-194, 5:83, 7:155-156, 9:129, 12:101, 14:40, 14:41, 20:25-28, 21:87, 26:83-85, 26:87-89, 28:16, 28:22, 60:4, 60:5, 66:8), with the exact start word and length so only the dua words show; plus 6 text cards of the duas taken from verses (2:213, 2:269, 14:27, 49:7 and others) with "مقتبس من سورة…" footnotes.
  - **Duaa from the Sunnah** (`dua_sunnah.json`): 68 missing duas of the book (numbers 55 to 148) with the tashkeel and the source footnote of the book (Bukhari, Muslim, Tirmidhi, Abu Dawud, Ahmad, Ibn Majah, Hakim and the grading), inserted before the salawat card.
  - **Ruqya** (`ruqya.json`): the missing sunnah ruqya (Ibn Majah 3527 "من حسد حاسد", "اللهم رب السموات السبع", the eye dua "ما شاء الله لا قوة إلا بالله اللهم بارك عليه", the seven dates), the verse ranges set to the book's (7:117-122, 10:79-82, 20:65-70), and new chapters from the book: calamity, worry and grief, distress, fever, sting and bite, black seed, honey, Zamzam, diseases of the heart, and the dua against Satan's hold.
- Texts were typed from the scanned pages (image-only PDF, no text layer), so one more read-through of the new cards against the book is worthwhile.
- Not compiled or run here. JSON files checked to parse, and every `q` range checked against the ayah counts.

# Booky 1.30.1 — prayer times match the official table

- The UAE method now matches the official table of Abu Dhabi (the screenshots of the Awqaf/Islamic Affairs app) **exactly** on 7, 9, 11 and 13 December 2026: all 24 times identical. Before, some times were 1 minute off on the other days.
- How: `PrayerMethod` gets per-time rounding (nearest, down or up; Asr rounds up, Isha down, the rest to the nearest minute) and its own sunrise angle (0.75 for the UAE table), with the fitted offsets `0, -4, +2, 0, +3, 0` (Fajr, Sunrise, Dhuhr, Asr, Maghrib, Isha). Fajr and Isha stay at 18.2 degrees. Other methods are unchanged.
- New unit test `abuDhabiMatchesTheOfficialTableOfDecember2026`. Not compiled or run here.
- Fitted to one week in December; if another month drifts by a minute, send me its table (or use Settings > Match an official timetable).

# Booky 1.30.0 — full control of the azkar reminders

- **One sheet per azkar reminder** (bell on the Azkar page, the reader menu, and Settings > Prayer alerts > Azkar > "Azkar reminders"). Four reminders: Morning azkar, Evening azkar, Azkar before sleep, and new **Friday** (opens the Friday sunnah chapter: Al-Kahf, salawat). For each one you set:
  - **Reminder** on/off (morning, evening and sleep start from your old settings);
  - **Time**: after a prayer (choose the prayer and 0 to 120 minutes after it) or a fixed time of day;
  - **Days**: any days of the week (Friday starts as Fridays only);
  - **Sound**: quiet (no sound or vibration, own notification channel) or with a **tone** chosen from the prayer tones (with preview);
  - **"Remind me later" button** on the notification: hides it and shows it again after 10 minutes (`AzkarSnoozeReceiver`);
  - **Send a test now**.
- New `azkar/AzkarAlertStore.kt` (prefs "azkar_alerts"); the scheduler gets one event kind `AZKAR_ALERT = 12` with the reminder id as tag, so the single-alarm machinery is unchanged; the old three kinds are no longer created.
- Azkar notifications use the new beads icon; the Sunnah reminders stay reachable from the same list.
- Not compiled or run here.

# Booky 1.29.0 — prayer settings in one place, DND delay, new notification icons, Memorisation moved

## Prayer: everything for each prayer in one section
- **Settings > Prayer alerts > "Each prayer"**: six rows (Fajr, Sunrise, Dhuhr, Asr, Maghrib, Isha), each showing a one-line summary. Tap one and a single sheet holds: the alert (off / short tone / adhan), the reminder before the prayer, how long to silence the phone (Do Not Disturb), when the silence starts, and "Use these settings for all prayers". The old separate "Alerts" and "Before and after prayer" sections are gone.
- Values are per prayer (`PrayerStore.pre/silent/silentDelay(prayer)`); until a prayer has its own value the old all-prayers value is used, so nothing set before is lost.
- **Do Not Disturb delay**: the silence used to start 1 minute after the prayer time, which cut off the alert and notification sound. It now starts after a delay chosen per prayer (2, 3, 5, 10 or 15 minutes, default **3**), so the adhan and the alert are heard first. If Do Not Disturb access is missing, choosing a silence time opens that permission page.

## Notification icons (modern, simple, one colour as Android requires)
- New small icons by type, matching the app: prayer time = mosque (`ic_stat_prayer`), reminder before = clock (`ic_stat_clock`), suhoor and imsak = crescent and star (`ic_stat_moon`), azkar = tasbih beads (`ic_stat_azkar`), sunnah of the day and chapters = eight-point star (`ic_stat_sunnah`), Rawatib = prayer rug and crescent (`ic_stat_rawatib`). `PrayerScheduler.notify` takes an `icon`.

## Memorisation (Hifz)
- Removed from Settings; now an icon at the top of the Quran page (next to Reading and Reciter).
- Not compiled or run here.

# Booky 1.28.0 — gradient colours, bigger and more modern widgets

## Gradient colours (Settings > Theme > Gradient, soft gradient or flat colour)
- New `ui/base/Gradients.kt`: soft gradients made from the chosen theme's own colours (all 6 themes, light and dark). Default is **on**; "Flat colour" in the Theme sheet turns every gradient off again (stored in `ReaderPrefs.gradients`; open screens rebuild when it changes).
- **Page backgrounds**: the page runs from the theme background at the top to a touch of the accent at the bottom (code-built screens through `pageFill`, XML screens through the window background; flat-colour views that equal the theme background are made transparent so the page shows).
- **Cards and tiles**: code-built cards (`PrayerUi.card`, azkar and Sunnah tiles) use `surfaceFill`; XML `MaterialCardView`s with one inner layout (Home tiles and the like) get a gradient on that layout. List rows in RecyclerViews, the app bar and toolbars stay flat.
- **Buttons, pills, rings, progress bars**: every `rounded(th.accent, …)` is now `accentFill(…)` (pills, selected chips, week dots, progress bars); filled Material buttons without an outline get the accent gradient with the same press ripple.
- Not done: the Quran mushaf page and the PDF reader keep their own paper/page colours.

## Widgets
- All widget text is bigger (about +4sp; +3 on the Shelf, whose texts are narrow).
- **Prayer widget (4x1) redesigned**: countdown block on the right, the five times as chips, the next prayer in a soft gold pill (`bg_widget_chip`, set from `PrayerWidget` with `setInt "setBackgroundResource"`); the picker preview shows the same.
- The Next prayer widget is now 2x2 so its bigger text fits; Quran mark and Prayer stay 4x1.
- Not compiled or run here.

# Booky 1.27.3 — widget picker fix

- **"Couldn't add widget" in the widget picker** (Quran mark and Prayer 4x1). Both layouts used a plain `<View>` (the gold strip and the divider line). Widgets are drawn by RemoteViews, which only allows a fixed list of views and does not include plain `View`, so the launcher could not build the widget or its preview. They are now `ImageView` with the same size and colour (`widget_quran_mark.xml`, `widget_prayer.xml` and both `_preview` files). `setBackgroundColor` on `wqStrip` works the same on an ImageView.
- Rule for later widgets: only FrameLayout, LinearLayout, RelativeLayout, GridLayout, TextView, ImageView, ImageButton, Button, ProgressBar, Chronometer, TextClock, AnalogClock, ViewFlipper, list views.
- Not compiled or run here.

# Booky 1.27.2 — Sunnah texts back to the book's print

The spelling corrections made to the Sunnah cards are undone, so the words are as printed in the book. "ﷺ" stays.
- Back to the print: على (sayyid al-istighfar, instead of علي), فأنه, وبحمد (in "سبحان الله وبحمد", 100 times), حسنه / سيئه (the reward of that dhikr), مأوي, إهدني, إقض, الأمن (in the sleep chapter and when taking off clothes).
- Not changed: the count words ("ثلاث مرات" and the like) are still shown as the card counter, not in the text.
- Texts regenerated from tools/sunnah_data1.py and sunnah_data2.py into assets/azkar/s_morning.json, s_qiyam.json, s_sleep.json, s_clothes.json. Not compiled or run here.

# Booky 1.27.1 — build fix

- `AzkarUi.kt`: `baselineAligned` is `isBaselineAligned` in Kotlin (the 1.26.0 build error).
- `ShareReceiverActivity.kt`: `setClipData` returns nothing, so the chained `addFlags` did not compile; the intent is now built in separate steps.
- Not compiled or run here (the GitHub build is the check).

# Booky 1.27.0 — change report (Share to Booky)

- **Share → Booky.** In a file manager, browser or chat, share a PDF (or tap Share on it) and "Booky" is in the list. It opens the Library and shows the same "add book" dialog as the + button: name, preview, then upload to Google Drive.
- New `ui/home/ShareReceiverActivity` (no screen, receives `SEND` and `SEND_MULTIPLE` for `application/pdf`). If you are not signed in yet it asks you to sign in first. With several files shared, the first is added and a message says to share the others one by one.
- `LibraryActivity` handles `ACTION_ADD_SHARED` in `onCreate` and `onNewIntent` and calls the existing `stagePickedPdf`, so the + button and Share use one code path (also when the Library is already open).
- Not compiled or run here.

# Booky 1.26.0 — change report (Daily Sunnah complete)

## The Sunnah page and Home tile
- **New Home tile "Daily Sunnah"** (full width under Azkar/Prayer) with today's Rawatib count; opens the new Sunnah page. The Azkar page's Sunnah group is now one card that opens the same page.
- **Sunnah page (`SunnahActivity`)**: ring with the twelve Rawatib rak'ahs of today, a tracker of five groups (2 before Fajr, 4 before Dhuhr, 2 after Dhuhr, 2 after Maghrib, 2 after Isha) with the prayer time of each — tap to tick, the ring, text and week dots update without redrawing the page; a row of the last seven days (filled = all 12, half = some); a streak line; the sunnah of the day (one card a day, taken in turn from all chapters); all chapters as tiles with today's progress; the book PDF guide opens from the top bar (`AzkarActivity` gets `EXTRA_GUIDE`).
- Shared tile/grid code moved to `AzkarUi.kt`.

## Reminders (bell on the Sunnah page)
- **Sunnah of the day**: on/off and time (default 09:00); the notification opens that card.
- **Rawatib**: a reminder after each group's prayer, sent only if it is not ticked yet.
- **Per chapter**: tap a chapter to go Off → Every day → Monday–Friday → Fridays. Each chapter has its own time linked to its place in the day (for example wudu 12 min before Fajr, morning azkar 30 min after Fajr, the Friday chapters on Friday morning). Tap opens the chapter. The closing page, ruqya and istikhara have no reminder of their own.
- All reminders use the existing single exact-alarm scheduler (`PrayerEvent` gets `tag`, kinds SUNNAH_DAY=9, SUNNAH_CH=10, RAWATIB=11; request codes 7390+/7400+, notification id 7220) and are off by default. Settings live in `SunnahStore` (prefs "sunnah").

## Content part 6
- Last chapters: before Friday prayer (6 cards), Friday (8), istikhara (3), closing (1). All 44 chapters, 299 cards, no verse spelling differences.
- The PDF guide `azkar-guide-sunnah.pdf` (14 MB) must be uploaded to the guides release.
- Not compiled or run here.

# Booky 1.25.4 — change report (widgets fix + Daily Sunnah part 5)

## Widgets
- **Widget picker showed white boxes with the app icon.** None of the nine widgets had a preview. Each now has a `previewLayout` (`res/layout/widget_*_preview.xml`) with sample data (next prayer, prayer times, prayer list, Quran mark, ayah, azkar, streak, reading, shelf). The layouts mirror the real ones and show a fixed sample, so the picker now shows what the widget will look like. Android 12 and newer use it; older versions keep the plain picker entry.
- **Book covers on the Shelf and Reading widgets were blurry.** The covers are saved 300 px wide, but the widget decoded them at a quarter (Shelf) or half (Reading) of that and the launcher then stretched them. A new helper `WidgetKit.cover()` decodes at full 300 px (about 0.5 MB per cover, safe for the widget memory limit).
- Shelf titles may use two lines, so long names such as "الدعاء ويليه الرقى للقح…" are no longer cut after the first line.

## Daily Sunnah part 5
- Eight more chapters, 64 cards in `assets/azkar/s_*.json`: voluntary prayers at home (4), on leaving a gathering (8), the good intention (1), one time many acts of worship (3), remembering Allah at all times (7), reflecting on blessings (5), finishing the Quran each month (2), ruqya (34).
- The ruqya verses are cards with the app's own mushaf text and ayah end signs (Al-Fatiha, opening of Al-Baqarah, 2:164, Ayat al-Kursi, 2:285-286, 7:54, 3:190-191, 23:115-118, 7:117-119, 10:79-82, 20:65-69, 37:1-10, 59:22-24, 17:82, 68:51-52, 72:3 and the last four surahs), followed by the du'as from the Sunnah.
- Not compiled or run here.

# Booky 1.25.3 — change report (Daily Sunnah, part 4)

Fourth part of the plan: seven more chapters of "1000 سنة في اليوم والليلة", typed from the book's pages word for word with their source lines.

- **Seven new tiles in "Daily Sunnah"**, 68 cards in `assets/azkar/s_*.json`: physical sunnahs of the prayer (11), ruku (4), sujud (17), after the prayer (17), meeting people (6), eating (8), drinking (5).
- Quran verses (the three surahs and Ayat al-Kursi after the prayer, Al-Isra 53) go through the app's mushaf text. Counts set where the book states them (3 istighfar, 10 times).
- Page 53 of the PDF is a picture only; the book's long sujud list is split into one card per item and the sitting hay'ahs are kept as the book writes them.
- Section entries added in `AzkarModel.kt` (`sunnah = true`); no other code changed.
- Not compiled or run here.

# Booky 1.25.2 — change report (Daily Sunnah, part 3)

Third part of the plan: seven more chapters of "1000 سنة في اليوم والليلة", typed from the book's pages word for word with their source lines.

- **Seven new tiles in "Daily Sunnah"**, 42 cards in `assets/azkar/s_*.json`: adhan (5), iqama (11), praying toward a sutra (3), questions about the sutra (6), voluntary prayers (6), sitting after the prayer (1), spoken sunnahs of the prayer (10).
- The book's own spelling and punctuation are kept (the iqama page is written without vowel marks in the book).
- Section entries added in `AzkarModel.kt` (`sunnah = true`); no other code changed.
- Not compiled or run here.

# Booky 1.25.1 — change report (Daily Sunnah, part 2)

Second part of the plan: seven more chapters of "1000 سنة في اليوم والليلة", typed from the book's pages word for word with their source lines.

- **Seven new tiles in "Daily Sunnah"**, 52 cards in `assets/azkar/s_*.json`: toilet (4), sunnahs of wudu (20), siwak (3), wearing shoes (2), clothing (4), entering and leaving home (9), going to the mosque (10).
- The ayah in the home chapter (An-Nur 61) goes through the app's mushaf text and ayah end sign.
- Section entries added in `AzkarModel.kt` (`sunnah = true`); no other code changed.
- Not compiled or run here.

# Booky 1.25.0 — change report (Daily Sunnah, first part)

First update of the plan in the project (`sunnah-1000-plan.md`): the book "1000 سنة في اليوم والليلة" (rasoulallah.net).

- **New group "Daily Sunnah" on the Azkar page** (same tiles): six chapters typed from the book, 55 cards in `assets/azkar/s_*.json`: waking up (3), Fajr (3), said in the morning (22), night prayer (7), Witr (2), before sleep (18). Cards use the existing reader, counter, favourites, share and the new search. Counts are set where the book says so (3, 4, 7, 100 times; 33 + 33 + 34).
- Layout of a card: the dua or sunnah text big; source line and "ثمرتها" (fruit) in the boxes under it, as in the book.
- How I made it: the PDF has no usable text (custom font encoding), so I read every page image and typed it; Quran words inside the text come from the app's mushaf text, not from the PDF. Nothing is taken from OCR.
- Small changes from the book's print, so you can check them: "~صلى الله عليه و سلم ~" is written ﷺ (as in the other azkar cards); evident misspellings corrected: على→علي (sayyid al-istighfar), فأنه→فإنه, وبحمد→وبحمده, حسنه/سيئه→حسنة/سيئة, مأوي→مأوى, إهدني/إقض→اهدني/اقض, الأمن→الأيمن; "ثلاث مرات" and similar count words are shown as the card counter. Book wording otherwise kept, including "رواه داود والترمذي" in the Mu'awwidhat card.
- **PDF guide "ألف سنة في اليوم والليلة"** next to Salah/Hajj/Umrah: downloads once from the `guides` release. **You must upload `azkar-guide-sunnah.pdf` (sent with this update) to that release**, otherwise the download fails. It never counts as a library book.
- Still to come (1.25.x): the other 32 chapters (wudu, mosque, adhan, salah, food, Friday ...), then 1.26.0 Home tile + tracker, 1.27.0 reminders.
- Not compiled or tried on a phone.

# Booky 1.24.3 — change report (azkar guides are not library books)

- The Salah, Hajj and Umrah guides open in the PDF reader and so left reading rows (`azkar-guide-*`) in the database, which fed the Library, finished list, statistics, heatmap, notes names, weekly summary and sync. Now every list, count, finished, statistics and unsynced query in `ProgressDao`, `BookmarkDao` and `HighlightDao` skips `bookId` starting with `azkar-guide-`. The guides still remember their page; they are just never listed, counted or uploaded. The Home and Library counts already came only from the books folder (the guides are in a separate `guides` folder).
- Not compiled or tried on a phone.

# Booky 1.24.2 — change report (azkar page as cards)

- The azkar page lists daily azkar, supplications and guides as **tiles, two to a row** (12dp gap, an odd last tile takes the full row), same look as the Home tiles: rounded card, icon in a soft circle, title, small line. Daily tiles also have a thin progress bar that fills in. Tiles fade in one after the other and shrink slightly when pressed.
- Code: `AzkarActivity.tile()` and `grid()` replace the old `group()` list.
- Not compiled or tried on a phone.

# Booky 1.24.1 — change report (fixes from your screenshots)

- **Two ayah endings**: the King Fahd fonts (Hafs and Tajweed) draw the number already inside a ring, and I was also writing the end-of-ayah sign U+06DD, which those fonts draw as a second, empty ring. I checked it by rendering both fonts: sign plus digits = two rings, digits alone = one ring. New `QuranFonts.endMark()` writes digits only for those two fonts and keeps the sign for the others (Amiri, Scheherazade, Indo-Pak). Used on the mushaf page, list view, tafsir, memorisation and azkar cards. Stored text is unchanged. (The small widget line still ends with the plain sign.)
- **Restore** button in the backup sheet is now Arabic ("استعادة...").
- **Home tiles**: the 6dp margins were on the outer sides (start/end are mirrored in Arabic), so the tiles touched. Swapped to the inner sides in both rows.
- **Azkar week days**: dots and day names are now centred in the same column, names are the short day names, today in bold.
- Not compiled or tried on a phone.

# Booky 1.24.0 — change report (azkar: fixes and new features)

**Fixes**
- Build fix carried over from 1.23.0: my bulk replace had corrupted four dialog calls (`androidx.appcompat.app.com.pdfreader...SheetDialog.Builder(` in `ReaderActivity`, `SettingsActivity`, `AzkarActivity` x2). They are now `com.pdfreader.app.ui.base.SheetDialog.Builder(`. If you built the 1.23.0 changes zip, it contained this error.
- Evening azkar card 17 had a stray `"tip": 1` in the data (a number where text belongs); removed.
- Ayat al-Kursi was missing from the morning and evening azkar; added as the first card of both. Saved favourites, last position and today's counts of those two sections are shifted/reset once so nothing points at the wrong card (`AzkarStore.migrate`).
- Turning on a reminder now asks for the notification permission (Android 13+); before, the reminder was silently never shown.
- Quran text in azkar cards now uses the Quran font chosen in Settings (it always used Amiri while the silent-letter fix assumed the King Fahd fonts).
- Old daily counts (older than 60 days) are deleted once a day so the azkar file does not grow.

**New (same style: palette, sheet dialogs, soft animations)**
- Search icon on the azkar page: type words without diacritics, results fade in, tap to open that card.
- The progress ring sweeps in and shows the percentage.
- Last 7 days as circles (they pop in one by one) and a streak counter; a day counts when the morning or evening azkar were finished.
- Not compiled or tried on a phone.

# Booky 1.23.0 — change report (all pop-ups look like the Appearance sheet)

- **Every pop-up dialog in the app** (Settings: tafsir tabs, reader options, sort, scroll direction, backup, storage; and all the others, 98 in 18 files) now uses one look: a rounded bottom sheet with the drag handle, palette colours, a title like the Appearance sheet, accent-coloured buttons, and the choices drawn as rounded cards with an accent outline on the chosen one (check boxes show a tick). It slides up from the bottom and slides down on close.
- How: new theme `Booky.AlertTheme` (`themes.xml`), new drawables `bg_dialog_sheet`, `bg_dialog_option`, `bg_dialog_item`, `ic_dialog_check`, layouts `k_dialog_item_single/multi/plain`, animations `k_sheet_up/down`, and `ui/base/SheetDialog.kt` (same calls as `AlertDialog.Builder`, anchors the dialog to the bottom). All `AlertDialog.Builder(` calls now use `SheetDialog.Builder(`.
- Not changed: the system date/time pickers, and screens that already had their own sheet (Appearance, the reader menu).
- Not compiled or tried on a phone.

# Booky 1.22.2 — change report (loading shimmer, haptics)

- **Library loading** shows shimmering placeholder blocks (a soft light band sweeps across each one) instead of the plain pulse. New `ui/base/Shimmer.kt`.
- **Haptics**: a confirm tick when a page is bookmarked and a light tick when a bookmark is removed (highlighting and Quran word hold already had one).
- Build fix: renamed `cancelLongPress` (clashed with `View`) in `MushafPageView.kt` and `colorFilter` (clashed with `Drawable`) in `NotesActivity.kt`.
- Not compiled or tried on a phone.

# Booky 1.22.1 — change report (Home polish, Quran silent-letter sign, press on every button)

- **Quran text**: the silent-letter sign (U+06DF) is now drawn as the small ring above the alef, as in the printed mushaf. I checked the King Fahd fonts: they draw U+06DF as a big dotted ring with a black dot, and have the proper small ring under U+06E0, so the display swaps it (same length, so search highlights still line up; stored text, copy and share unchanged). Other fonts keep their own sign. This replaces the 1.21.3 approach of hiding the sign (the mushaf page, list view, tafsir box, memorisation, azkar and ayah widget all go through `QuranFonts.fix`).
- **Home**: less space under the header (Today card top margin 16dp to 8dp), the four tiles share one minimum height, and the prayer countdown uses fixed-width digits on one line so it does not jump.
- **Whole app**: every button now has the same soft press as the cards and tiles. Screen slide, cover zoom, animated progress bars and list fades were already in the app.
- Not compiled or tried on a phone.

# Booky 1.22.0 — change report (notes search and export, word meanings)

- **Notes and highlights page**: search box, colour dots to filter by highlight colour, a colour dot on every highlight, and cards that fade in. Tap a book's name (⇪) to share that book's highlights and notes as one HTML page.
- **Quran word meanings**: hold a word on the mushaf page (Hafs) to see its meaning and transliteration. The first time an ayah is opened it needs the internet (api.quran.com, only the ayah number is sent); after that it is kept on the phone. English meanings only.
- Already in the app, so not rebuilt: page scrubber with preview, dark pages, sepia/themes, four highlight colours in the reader.
- Includes 1.21.3 (black dots removed) and 1.21.4 (Home greeting always visible).
- Files: `ui/notes/NotesActivity.kt`, `res/xml/update_file_paths.xml`, `quran/WordMeaning.kt` (new), `quran/MushafPageView.kt`, `quran/QuranReaderActivity.kt`.
- Not compiled or tried on a phone.

# Booky 1.21.4 — change report (Home greeting always visible)

- **Home greeting** ("Good afternoon, Bader") was hidden at the top of Home by the opening animation and only showed after scrolling. The animation on the greeting is removed, the text colour is set explicitly, the header background is transparent, and the greeting is forced visible when Home is set up.
- Includes 1.21.3 (black dots removed from the Quran).
- Files: `res/layout/activity_home.xml`, `ui/base/Motion.kt`, `ui/home/HomeActivity.kt`.
- Not compiled or tried on a phone.

# Booky 1.21.3 — change report (black dots removed from the Quran)

- **Black dots after some words are gone** (e.g. after the last word in لِتَبْتَغُوا، وَلِتَعْلَمُوا، فَفَسَقُوا). Cause: the silent-letter sign U+06DF was drawn by the Quran fonts as a filled dot. It is now hidden when the text is shown (mushaf page, list view, tafsir ayah box, memorisation, azkar, ayah widget). The stored text, search, copy and share are unchanged.
- Files: `quran/QuranFonts.kt`, `quran/QuranReaderActivity.kt`, `quran/MemorizeActivity.kt`, `tafsir/TafsirActivity.kt`, `azkar/AzkarModel.kt`, `widget/BookyWidgets.kt`.
- Not compiled or tried on a phone.

# Booky 1.21.2 — change report (one-line header, greeting back)

- **Home header is one line**: the greeting ("Good morning, Bader") and the settings gear share one bar. The collapsing header was removed, which also fixes the greeting that disappeared in 1.21.1.
- Added `HANDOVER.md`: the system and handover file (architecture, how Bader works, traps, state).
- Not compiled or tried on a phone.

# Booky 1.21.1 — change report (choose which tafsir and translation tabs show, greeting higher)

- **Settings → Quran, prayer and azkar → "Tafsir and translation tabs"**: a tick list of every source (Muyassar, al-Sa'di, Ibn Kathir, al-Tabari, al-Baghawi, al-Mukhtasar in Arabic, English and Bengali, reasons of revelation). Untick any you do not want; they disappear from the tab row. At least one always stays (Muyassar if you untick all), and the row hides itself when only one is left.
- **Home**: the "Good morning" greeting moved up (less empty space under the status bar).
- Not compiled or tried on a phone.

# Booky 1.21.0 — change report (listening timer, notes page, storage, backup, azkar widget)

- **Quran page number** is no longer under the camera: in full screen it is drawn at the bottom centre of the page; the surah name and juz stay in the top line.
- **Listening timer**: "Play a passage" has a new "Stop after" choice (off, 15, 30, 45, 60, 90 minutes). Listening already continued with the screen off, with repeats and reciter choice; the timer stops it by itself for sleeping.
- **Notes and highlights** (Settings, Library and sync): one page with every highlight, note and bookmark of every book, grouped by book. Tap an entry to open the book at that page; the menu shares everything as text.
- **Prayer**: the prayer-time notification and the adhan notification have an "Azkar after prayer" button that opens the azkar. (Silencing the phone after the adhan was already in prayer settings.)
- **Backup** now also keeps the Quran position, marks and notes (shelves were already included). Before restoring, a preview shows what the backup contains (books, bookmarks, highlights, shelves, Quran) and where it came from.
- **Widgets**: new "Today's azkar" widget (percent done and which of morning, evening and sleep are finished). The next-prayer widgets already existed.
- **Storage** (Settings, Library and sync): space used by books, covers, guides, recitations and tafsir, with a clear button for each.
- Not compiled or tried on a phone.

# Booky 1.20.1 — change report (tidy Home, shorter Settings)

- **Home header** is now only the greeting and the settings gear. The daily-goal ring, the "in progress / pages this week / finished" line, the trophy, the shortcut chips (stats, shelves, finished), the sync and streak pills and the "this week" card moved to the **Library page** (a summary card with the ring at the top, then the pills, chips and this-week card; the trophy is in its toolbar).
- **Settings is shorter**: 4 sections instead of 7 (Appearance and reader, Library and sync, Quran prayer and azkar, Account and updates), about 18 rows instead of about 33. The four reader switches are one row with a tick list, the scroll direction is one row, the two "clear" rows are one "Clear data" row, shortcuts that Home already has (Quran, Prayer times, Azkar, Shelves, Stats, Finished) were removed from Settings.
- **Every row has an icon** now (new icons: language, user, cloud, history, Wi-Fi, update, screen, lock, font), including the brightness slider and the dark-hours rows.
- Not compiled or tried on a phone.

# Booky 1.20.0 — change report (Library page, Settings, Quran fonts)

- **Library is its own page**, opened from the Library tile on Home. It has the books grid, Reading now, the smart filters, search, sort, refresh, the add (+) button and the upload/download status. Home keeps only the header, Today card, Continue reading, the four tiles, this week and the sync/streak pills.
- **Three dots replaced by a gear** that opens Settings. The old menu items now live in Settings under a new **Library** section: order of books, Shelves, Reading stats, Finished books, Sync now (Appearance and Settings were already there). Small shortcut chips on Home open Reading stats, Shelves and Finished.
- **Settings search box** at the top: type a word and only matching rows (and their sections) stay.
- **Quran fonts**: a "Quran font" row in the Quran reader menu and in Settings opens a picker with a preview card per font: Amiri Quran (default), Uthmanic Hafs (King Fahd Complex), Tajweed colours (King Fahd coloured font), Indopak (Noorehuda), Scheherazade New. It changes only the Quran text; azkar cards keep their font. The reader reopens at the same place after you choose.
- Font licences are in `assets/quran/fonts/FONTS-LICENSES.txt`. Not used: PDMS Saleem (its licence forbids distribution inside an app).
- Not compiled or tried on a phone. Tajweed colours need a phone whose Android draws colour fonts; otherwise the text is plain black. The Indopak font has no alef-wasla letter, so it is shown as a plain alef.

# Booky 1.19.0 — change report (new home page)

- **Today card** at the top: one card that follows the day. Shortly before a prayer it shows the countdown; in the morning, evening and at night it shows that azkar with today's progress (the bar fills when the page opens); around midday it offers to continue the Quran. One big button does the main thing.
- **Four big tiles** replace the three separate cards: Library, Quran, Azkar, Prayer. Library scrolls to your books and shows the book count; Quran shows where you stopped and the wird; Azkar shows today's progress; Prayer shows the next prayer and the countdown.
- **Motion**: the tiles pop in one after the other, every tile and the Today card shrink slightly while pressed, and the Today card fades to its new content when the time of day changes.
- The "Continue reading" card, weekly summary and book rows are unchanged. The Quran card's khatma/bookmark pill is no longer on the home page (it is still inside the Quran screen).
- Not compiled or tried on a phone.

# Booky 1.18.1 — change report (corrections)

- **Arabic**: the colour names (بوكي، كلاسيكي، ورقي، سماوي، نعناعي، محيطي، غابي، وردي، رمادي، أسود) and the scroll direction buttons (عمودي / أفقي) are now Arabic in the Arabic app. I searched the rest of the app and the string files for English left in Arabic mode; nothing else was found.
- **Sleep azkar**: the page that explained blowing in the hands and listed the three surahs hid Surah Al-Ikhlas (the verses had no room). It is now two cards: the instruction page with the hadith, then a separate Surah Al-Ikhlas card (3 times), followed by Al-Falaq and An-Nas as before. The sleep list has 19 cards.
- **Quran player**: it is now solid and the page is lifted above it (also in full screen while reciting), so no text is hidden behind it.
- **Books, download button**: the arrow was off-centre and cut. The button has no inner padding now, a centred arrow drawn for Booky, and the delete button next to it was fixed the same way.
- **Finished books**: the summary text and the month letters were white; they now use the theme's text colour on that card (dark on the light Booky card, light on dark themes).
- Not compiled or tried on a phone.

# Booky 1.18.0 — change report (3 more Azkar sections)

- **Dua from the Quran** (36 cards): the opening praise and salawat page, then the 34 Quranic supplications. The verses come from the app's own mushaf (never retyped), showing only the dua part of a verse where the guide does (for example «ربنا آتنا في الدنيا حسنة…», «رب زدني علما»). Where a verse had to show more than the guide's page (2:286 starts at «ربنا لا تؤاخذنا»), the same range as the guide is used.
- **Ruqya** (35 cards): the Quranic ruqya verses (Fatiha, Baqara 1–5, 164, 255, 285–286, and the rest from the guide), the three Quls with the note box and the count (3), then the ruqya from the Sunnah (scorpion, Hasan and Husayn, Jibril's ruqya, «بسم الله الذي لا يضر…» ×3, «بسم الله» ×3 + «أعوذ بالله…» ×7, visiting the sick, the dust ruqya), the sidr leaves and Fatiha-in-water treatments, and the notes page.
- **Dua from the Sunnah** (45 cards): 42 duas, each with its hadith box and footnote, then the pages «times and places where du'a is answered» (20), «etiquette of du'a» (17) and «obstacles to the answer» (9). A dua that continued over two pages in the guide is one card here.
- Same card design, counter, vibration, favourites, share and resume as the other sections. They are supplications, so they do not count in the daily progress ring.
- New card feature: a Quran card can show only part of a verse (`q` has two optional numbers: first word, and how many words of the last verse to keep).
- **Please check**: all typed texts (everything except the Quran verses) were typed from page images. Read them once. Spots I could not read well: the small footnote (5) of the «كلمات الله التامة» card (I wrote the standard reference Bukhari 3371), item 9 of «obstacles to the answer» (tiny text), the gap in item 6, and the Aisha/Ibn Abbas wording in the long hadith boxes. Not compiled, not tried on a phone.
- Files: `assets/azkar/dua_quran.json`, `ruqya.json`, `dua_sunnah.json`, `AzkarModel.kt`. Version 1.18.0 (offset stays 5000).

# Booky 1.17.0 — change report (new Azkar section)

- **Build fix**: the release step no longer stops when the runner has no `apksigner`; it verifies the signature with the apksig library (same one Gradle signs with) and prints the certificate SHA-1 as before. If even that is impossible it only warns.

- **Azkar hub** (Prayer screen → sun icon, Prayer settings → Open the azkar, or the new **Azkar card on the home page**): today's progress ring, the daily azkar, the supplications and the PDF guides, all in the colours of the theme you chose (frame, title bar, accent, text follow Light / Dark / your theme).
- **Cards written in the app, not a PDF**: every page of your guides was typed as a card with the same layout: title bar, basmala, big text, count line («٣ مرّات», «100 مرة أو 10 مرات»), the hadith box and the footnotes. Quran verses (Ikhlas, Falaq, Nas, Ayat al-Kursi, last two ayat of Al-Baqarah, Az-Zukhruf 13–14) come from the app's own mushaf, so they are never retyped. The big text uses the Cairo font (a free Arabic font close to the guide's bold style); the verses use the Quran font.
- **Sections now**: Morning azkar (17 cards), Evening azkar (18), Azkar before sleep (18 incl. the sleep sunan), Travel supplications (6), Istikhara prayer (1), Congratulating on a newborn (1).
- **Guides kept as PDF**: How to pray, Hajj guide, Umrah guide. They are not inside the APK: the first tap downloads the file once from your GitHub release (with resume), then it opens offline in Booky's own PDF reader.
- **Features on every card page**: tap anywhere (or the counter) to count; vibration on each tap and a longer one when a card is finished; automatic move to the next card; favourites (star) with a Favourites list; the page you stopped at is remembered per section; share a card as a picture in the current theme (with its hadith and source) plus the text; daily progress on the hub and the home page; "start today's count again".
- **Reminders**: Morning (40 min after Fajr) and Evening (30 min after Asr) as before, plus a new **azkar before sleep** reminder at a time you choose (default 22:00). Set from the hub's bell or Prayer settings. A reminder opens the cards directly.
- **Files**: `assets/azkar/*.json` (card texts), `res/font/cairo_*.ttf` (Cairo, OFL licence in `assets/azkar/Cairo-OFL.txt`), new `guides/` folder with the three PDFs; the release workflow uploads them once to a separate "guides" pre-release (never offered as an app update).
- **Version code**: `version.properties` is rewritten (`VERSION_NAME=1.17.0`, `VERSION_CODE_OFFSET=5000`; a bigger offset can only make the new build newer than the one installed). If your own file had a different offset above 5000, keep yours.
- **Please check**: all card texts were typed by reading the page images of your PDFs (diacritics, hadith wording, footnote numbers). Read them once against the PDFs. Not compiled and not tried on a phone: the card layout on small screens, the pager direction (swipe left = next), vibration, sharing, the download of the guides, the new home card.
- **Next (1.18)**: Dua from the Quran, Ruqya, Dua from the Sunnah.

# Booky 1.16.1 — change report

- **Build fix**: the GitHub build stopped at "apksigner was not found". The signing check now looks for apksigner in every place the Android SDK can be, and installs the Android build-tools itself if they are missing (`.github/workflows/release.yml`).
- **Update page**: the "Update repository" and "GitHub token" sections are removed. The app keeps updating from the repository it was built from.
- **Rows**: in Settings, Quran and prayer, prayer settings, the Quran sheets and the reader menu, the current value ("Downloaded, works offline", "Method, adhan, location"...) is now under the title, in smaller text. Long titles no longer break into pieces.
- Not tested on a phone.

# Booky 1.16.0 — change report (language step 2, widgets)

- **Language, step 2 of 2**: the Quran (home, reader, search, khatma, memorise, audio), prayer times (screen, settings, Qibla, month table, notifications), azkar and tafsir screens now follow the app language (Settings → Language). In English mode the labels, prayer names, Hijri/Gregorian dates, calculation methods, tones, cities and numbers are English; the Quran, tafsir and azkar texts and surah/reciter names stay Arabic.
- **Prayer widget** is now one line (countdown + the five times, next one in gold; resizable to 4×1).
- **Ayah of the day widget** is one line (a short ayah, tap opens its tafsir).
- **Khatma widget** rewritten: it can no longer fail silently (if anything goes wrong it shows an "Open the Quran" button), it redraws when the language changes, and it is compact (4×1).
- Not tested on a phone: all widgets on the launcher, the khatma widget fix (the cause of "not working" could not be reproduced without a device log), right-to-left/left-to-right mirroring in English mode, and the wording of the English texts.

# Booky 1.15.0 — change report (language: Arabic / English)

- **One language for the whole app**: Settings → Appearance → Language: *Follow the phone* (default), *العربية* or *English*. The app restarts in the chosen language; on Android 13+ it also appears in the phone's per-app language settings.
- **Step 1 of 2**: library, reader, settings, stats, shelves, finished shelf, upload/edit, backup, login, menus, dialogs, goal reminder, reading widget and update messages are translated.
- In English mode the Quran, prayer and azkar screens still show their Arabic labels (step 2, version 1.16); Arabic texts (ayat, tafsir, azkar) always stay Arabic.
- The Appearance sheet, prayer names (Fajr…Isha) and digits now follow the app language.
- Not tested on a phone: RTL mirroring of library screens in Arabic mode, widgets/notifications language on Android 12 and below.

# Booky 1.14.0 — change report (widgets, azkar, memorisation)

- **Five new home-screen widgets** (long-press the home screen → Widgets → Booky), all in the dark-green Quran style:
  - **Next prayer** (2×1): name, time and a live countdown; in Ramadan it shows the next imsak or iftar instead.
  - **Prayer times** (3×3): the five times, the next one highlighted with the time left; Maghrib reads «المغرب · الإفطار» in Ramadan.
  - **Reading streak** (2×2): streak days, today's page goal with a bar.
  - **Ayah of the day** (4×2): one ayah a day (from the shorter ayahs so it fits); tap opens its tafsir.
  - **Library shelf** (4×2): the three books read most recently; tap opens the library.
  The existing Prayer, Continue reading and Quran mark widgets are unchanged.
- **Azkar** (new screen: Settings → Azkar, the sun icon on the prayer screen, or the reminder): morning and evening lists, offline, tap a card to count
  it down, counts kept for the day, progress at the top. Ayat al-Kursi and the last three surahs come from the bundled mushaf text; the rest are the
  well-known supplications in short form. Optional reminders (Prayer settings → الأذكار): morning 40 minutes after Fajr, evening 30 minutes after Asr.
- **Memorisation** (ayah menu «الحفظ», or Settings → Memorisation): one ayah at a time; «إخفاء كلمات» hides more words step by step (every third, every
  second, all), tap a hidden word to check it, a repetition counter, «حفظتها» marks the ayah; what you memorised is counted per surah (shown in the surah list).
- Not compiled here (no Android SDK) and not tried on a phone: all of the above, especially the widget layouts on your launcher. Check the azkar wording
  against a trusted book (such as Hisn al-Muslim) before relying on it. The memorised marks are kept on this phone only (not synced).

# Booky 1.13.3 — change report (menu look)

- **Overflow menus** (library, Stats, Settings, Shelves and the other toolbars) are now a rounded card in the theme's card colour with a thin edge, a soft lift
  and slightly smaller text, opening just under the button. They follow light, dark and every palette.
- The source line is removed from the tafsir code as well (it was already off the screen in 1.13.2; if you still saw it, that build was not installed yet).
- Not tried on a phone: how the menu looks on each palette.

# Booky 1.13.2 — change report (smaller books, cleaner tafsir)

- **Library**: three books per row instead of two, with smaller badges, text and buttons.
- **Tafsir**: the stray «¥» footnote marks in the source text are removed, and the credit line under the text is gone from the screen (the source and
  licence, Tafsir Center for Quranic Studies, CC BY 4.0, stay named here and in the README).
- Not tried on a phone: the three-column card layout.

# Booky 1.13.1 — change report (build fix)

- Fixed the build error in the Reading stats page (`baselineAligned` is `isBaselineAligned` in Kotlin). Nothing else changed from 1.13.0.

# Booky 1.13.0 — change report (Ramadan, tafsir and translation, alert tones)

- **Ramadan mode** (Prayer settings → رمضان): automatic from the Hijri date, or always on / off. In Ramadan the prayer screen shows the day of Ramadan and a live
  countdown to iftar (while fasting) or imsak; Maghrib is called «الإفطار» in the alerts, the reminder and the home card. Optional **imsak** alert (0, 5, 10 or
  15 minutes before Fajr, default 10) and **suhoor** reminder (0 to 60 minutes before imsak, default 30). They use the reminder tone and work offline.
- **Tafsir and translation**, new screen opened from an ayah's menu («التفسير والترجمة») and from Settings. Sources: التفسير الميسر (inside the app, always
  offline), السعدي, ابن كثير, الطبري, البغوي, المختصر في التفسير in Arabic, a concise English commentary, a concise Bengali commentary, and أسباب النزول. Next /
  previous ayah, jump to a surah, the last source is remembered.
- **Offline**: the sources other than Muyassar come from one database (about 214 MB) that the app downloads once, in the background, with a notification and
  Pause. It continues where it stopped (also after closing the app), the whole file is checked (SHA-256) before use, and it is kept in the app's private
  storage. After that no internet is needed. It is not inside the update zip because of its size. Source: Tafsir Center for Quranic Studies (tafsir.net),
  CC BY 4.0, shown on the screen. The English and Bengali entries are short commentaries, not word-for-word translations.
- **Alert tones**: ten new short tones made for this app (glass, bell, crystal, harp, marimba, soft, triple, echo, drop, pop) next to the old chime. Pick one for
  the short alert and one for reminders (before a prayer, suhoor, imsak); tap a name to hear it. «نغمة من الهاتف…» opens the phone's own notification sounds
  (that is where a Samsung or other phone's message tones are). The adhan service uses the chosen short tone when no adhan file was picked.
- Not compiled here (no Android SDK) and not tried on a phone: all of the above. The database table and column names come from the project's published notes
  and were not checked against the real file. Apple's and Samsung's own tones cannot be bundled; the new tones are original, in the same simple style.

# Booky 1.12.0 — change report (one look for the whole app)

- **One theme everywhere.** The library, PDF reader, Quran, prayer screens, stats and settings now share the same colours. The Quran and prayer screens
  no longer have a look of their own: they read the app theme. New default palette **Booky** (cream and gold by day, deep green and gold by night);
  the other eight palettes are still there. Light / Dark / System and the palette are chosen in one place: **Appearance** (library menu, Settings,
  Quran reader menu «المظهر»). If you had picked a palette before, it is kept; only an untouched install switches to Booky.
- **Flat headers.** In Booky the header band, status bar and navigation bar match the page; the bar icons switch between dark and light by themselves
  in every palette. The PDF reader's overlay bars and the goal ring follow the theme too.
- **New outline icon set** (37 icons): thin round strokes with a faint shadow above and below, same style on every screen; the emoji on the main-page
  cards and the old system icons are replaced.
- **Simpler main page**: Continue reading first, then the Quran and Prayer cards side by side (Prayer shows the next prayer and a live countdown; the
  five times are on the prayer screen), then the library. The menu is shorter: Search, Finished (trophy), Refresh, then Sort, Shelves, Reading stats,
  Appearance, Settings. The «القرآن» menu item and the separate heatmap item are gone (the heatmap opens from Reading stats).
- **One Settings page** with sections: Appearance, Reading, Quran and prayer, Sync and storage, Account and updates. Same controls as before, plus one-tap
  links to the Quran, prayer times and prayer alerts/calculation.
- **Reading stats** rebuilt: streak, this week, total time, books finished, Quran streak and khatmas, a 7-day Quran minutes chart, one card per book with a
  progress bar, and the heatmap link.
- Not compiled here (no Android SDK) and not seen on a phone: the Booky palette in dark and light, the flat header on every screen, the new Settings
  and Stats pages, the home cards, and the PDF reader overlay colours. PDF reading has no per-day record, so the 7-day chart is for the Quran only.

# Booky 1.11.1 — change report (lighter main page)

- **Library header**: the search bar is gone; a magnifier in the toolbar opens a search field over the toolbar (the library filters as you type, closing it clears the filter).
  The blue header is smaller (smaller greeting, goal ring and padding).
- **Finished shelf** removed from the page; a small trophy button in the toolbar opens the Finished list.
- **«كلمة كاملة»** removed from the Quran home and the reader's search sheet (search matches words as before, not whole-word only).
- Not tested on a phone: the toolbar search field and the smaller header.

# Booky 1.11.0 — change report (Quran home, prayer card on the main page)

- **Prayer times moved out of the Quran**: a card on the main (library) page shows the next prayer, a live countdown and the five times; tap it for
  the full prayer screen. The 🕌 button on the Quran screen and the menu item are gone (the home-screen widget is unchanged).
- **Quran home screen redesigned** in the reader's theme (paper / white / night with the gold accent): back and reading/reciter icons instead of emoji,
  one rounded search field with a whole-word chip, two cards (continue reading, khitma), tabs as chips, and the lists as rounded cards.
- **Page number next to the Juz'** in the top line when the camera is in the middle of the band (it was hidden behind the camera).
- Not tested on a phone: the new Quran home and the main-page card.

# Booky 1.10.1 — build fix

- Fixed the compile error in the Qibla compass (a colour value was too large for an Int).

# Booky 1.10.0 — change report (Prayer times, camera fix)

- **Prayer times** (new): menu «🕌 مواقيت الصلاة» in the library menu and the 🕌 button on the Quran screen.
  - Times are calculated on the phone, offline, with the UAE official method tuned to match the table you sent: Abu Dhabi on 7 Dec 2026
    gives 05:32 · 06:50 · 12:16 · 15:15 · 17:37 · 18:55 (checked by a test). Other methods: Umm al-Qura, MWL, Egypt, Karachi, ISNA, Kuwait, Qatar, Gulf, Singapore, Turkey; Asr standard or Hanafi.
  - Place: automatic by GPS, any of about 140 cities (Arabic or English search, all emirates included), or typed coordinates.
  - Main screen: next prayer with a live countdown, the six times, Hijri and Gregorian date, day by day, midnight and last third of the night.
  - Alerts per time: the adhan (a foreground player with a Stop button, works with the screen off and after a restart), a short tone, or none;
    reminder 5-30 minutes before; optional silent mode after the adhan; your own adhan file (and a separate one for Fajr) copied into the app.
  - Settings: method, Hijri day shift, minute adjustment per time, «مطابقة جدول» (type the six times of any printed table and the app matches it), permissions status.
  - Month table, Qibla compass (phone sensor, turns green and vibrates when you face the Kaaba), home-screen widget with countdown.
  - Alarms: one exact alarm for the next event, re-armed after a restart, an update, a clock or time-zone change, at every app start and every 6 hours.
- **Full screen camera band**: the page now really draws under the camera (the white strip is gone) and the top line uses that band.
- **Search results**: the ayah text is now in the reader's text colour (it was dark blue on dark), with the surah chip clearly apart.
- Menu: «المصادر» removed.
- Not tested on a phone (no SDK here): all of this UI, the alarms, the adhan player, GPS, the compass and the widget. The adhan sound itself is not bundled (no free recording could be verified): choose a file in the settings; until then a short built-in chime plays.

# Booky 1.9.1 — change report (Quran: top line, search, menu)

- The corner full-screen button is **removed**. Full screen ends with a double tap anywhere, or the Back button (it shows the bars).
- **One top line on the page**: surah on the right, Juz' on the left, the page number in the middle. In full screen the line uses the camera
  band (the page draws into the display cutout); with a camera in the middle the page number sits beside it. The bottom page number is gone.
- **Search** is a dark bottom sheet in the reader theme: a clean RTL field, a small grey hint, chips for «كلمة كاملة», السور and الأجزاء, and a «بحث» button.
- **Results** are cards: the surah name is a bold gold chip, the ayah number and page are small grey, the ayah is in the Quran font with the found words marked.
- **Menu** is shorter: short labels with the current value on the left (reading, reciter, view, theme, turn style), no long hints.
- Not tested on a phone: the camera band on different notch shapes, the sheets' look and keyboard behaviour.

# Booky 1.9.0 — change report (Quran: other readings)

- **Four more readings** next to Hafs: ورش عن نافع، قالون عن نافع، الدوري عن أبي عمرو، شعبة عن عاصم. Choose with 📖 on the Quran home screen
  (the Quran opens in it) or «القراءة» in the reader menu (pop-up).
- Each reading is shown as **its own printed mushaf page** (15 lines, 604 pages, its own words, signs and ayah numbers), drawn with its own
  King Fahd Complex (KFGQPC) font, because the words and the ayah counting differ from Hafs (Warsh and Qalun count 6214 ayat, Al-Duri 6217).
  The text is not edited. Page, line and ayah data come from the quran-ws dataset (CC BY 4.0); credits are in the menu «مصادر القراءات والتسجيلات».
- **One progress mark for all readings**: it is kept in Hafs numbering and converted by surah and ayah, so switching reading keeps your place
  (where a reading divides an ayah differently, the nearest ayah is used). Notes, history and the widget work as before.
- **Recitation** for Warsh (4 reciters), Qalun (2) and Shu'ba (1): the recordings are one file per surah, and each ayah is played as a slice of it,
  with the same highlight, repeat and skip as Hafs. The ayah timings (about 0.6 MB per reciter) are downloaded once from QUD Technologies - Quranic
  Universal Audio, then work offline. **Al-Duri is text only**: no per-ayah source was found.
- The tafsir, search, intro and the list view stay in Hafs; a reading is shown as printed pages only (the menu says so).
- The app grows by about 7 MB (text, pages and fonts of the four readings).
- Tests: every reading has 604 pages of 15 rows, every word shown once and in order, every ayah has its ring, the Hafs map round-trips, timings parsing.

---

# Booky 1.8.1 — change report (Quran full screen: double tap anywhere, see-through player)

- **Double tap anywhere** now turns full screen off (and on again): on the text, the margins, the page header/footer, over the player.
  It is watched for the whole reader screen, not by one view, so a slow double tap (up to about 0.4 s) works too. Before, the page held
  back nothing, so a slow double tap was read as two single taps and nothing visible happened.
- A single tap on an ayah now waits about 0.4 s before opening its actions, so the first tap of a double tap never opens the sheet.
- **Player in full screen**: while a recitation plays, the player bar (previous / play-pause / next / stop / repeat) shows over the page,
  see-through (78 %) so the text behind can be read. When nothing plays it hides again and the small "show bars" corner button returns.
- With the bars shown the player is solid as before; the bottom padding of the pages is unchanged.

---

# Booky 1.8.0 — change report (Quran: khitma progress mark and history)

- **Khitma progress** (tap an ayah → «تقدم الختمة»): ONE mark through the whole Quran. Setting it deletes the old one and puts the new
  one there; it is the progress only (it moves only when you set it, forward or back). The first time it asks when the khitma started
  (today / yesterday / a week / two weeks / a month ago). This replaces the colour marks and «قرأت إلى هنا» in the menus
  (your old marks stay in the saved data, hidden, nothing is deleted).
- **Finished = the mark reaches the last ayah**: the khitma is added to the **history table** and a dialog shows days taken, time spent
  and whether it is your fastest khitma, then offers a new khitma.
- **Table** (Quran home → tab «الختمات»): the running khitma, number of khitmas, average / fastest / longest days, ayat and pages per day,
  minutes per day, average time per khitma, reading streak, and every finished khitma with dates and time.
- **Time spent**: counted while the reader is open and you touch the screen (or a recitation plays); a phone left on the table does not add time.
- **Motivation line** on the table and in the khitma dialog: milestones at 25 / 50 / 75 %, streak, and today's target when you set one.
- **Optional target** (khitma dialog → خيارات): choose a number of days or none (default none, so no daily wird nagging).
- Continue card on the main screen, the reader menu and the home-screen widget now follow the progress mark (% and place).
- Removed the marks-list button from the page corner; only the "show bars" button stays while the bars are hidden.
- When two phones set the mark, the one set last wins (it can now be moved back). Reading time is never lost in a merge.
- Tests: one mark replaces the old one, back moves, finish writes the history, merge, stats, streak, old saved state.

---

# Booky 1.7.0 — change report (Quran: marks, full screen, continue from my mark)

- **Marks you can see**: a marked ayah now has a coloured tint behind it, a coloured ring and a bookmark ribbon on top of the ring
  (notes keep a small dot). Before, it was one tiny dot.
- **Mark colours** (gold, green, red, blue): tap an ayah → «إضافة علامة» → pick a colour. Tap it again to change the colour or remove the mark.
- **Marks list** (menu → العلامات, or the bookmark button in full screen): newest first, filter by colour, tap to go there, long-press to remove.
- **Easy full screen**: menu → «ملء الشاشة»; double tap the page; tap the page margin. While the bars are hidden two small buttons sit in the page
  footer: show the bars (left) and the marks list (right). The Back button shows the bars first; the next Back leaves.
- **Continue from my mark**: a «تابع من العلامة» chip on the Quran card of the main screen, the menu item «المتابعة من آخر علامة», and a new
  home-screen widget «Booky» → Quran mark (long-press the home screen → Widgets). "My mark" = the mark you added or recoloured last.
- The marks tab of the Quran home shows the colour dot, newest first. Old marks keep working (they become gold).
- Tests: mark colours, newest mark, merge between phones, and loading an old saved state.

---

# Booky 1.6.1 — build fix

- Fixed the build error in `UpdateEngine.kt` (`async` must be called on the coroutine scope). No other change.

---

# Booky 1.6.0 — change report (Quran: the printed page on one screen)

- **Whole page on one screen**: the Quran page view now shows the printed 15-line Madani page (8 lines on pages 1-2) with every
  line justified to the same width, surah banner, basmala, end-of-ayah rings, page number and juz/surah header. No more
  scrolling inside a page. Layout data: the `quran-qcf4` package (MIT licence, Mohamad Hajj Rabee); only the placement of
  words on lines is used - the text shown is still our own verified Tanzil text, in the Amiri Quran font.
- **Turn style** (menu): swipe left / right like a book, or scroll up / down. Remembered.
- **Text size and line spacing** (menu): the text is fitted so the page always fits; you can make it smaller, narrower or tighter.
- **Keep the screen on** while reading (menu, off by default).
- **Hide the bars**: tap the margin of the page to hide / show the header, the player and the system bars; or turn on
  "hide the bars while reading" in the menu so they hide after you turn a page.
- Tap an ayah for its actions as before; the ayah being recited, the ayah you jumped to and search words are highlighted;
  bookmarks and notes show as small dots on the ayah ring. Progress and the khatma work as before.
- The page view is now the default (the continuous list is still in the menu). Page numbers in the page view follow the
  printed mushaf; a few pages differ by one from the old list-view numbers.
- Tests: the layout file (604 pages, 15 lines, every word and ring exactly once, surah banners, basmalas) and the
  line-justification maths.

---

# Booky 1.5.0 — change report (small in-app updates, like AIy)

- **Small updates**: the phone downloads a patch of a few MB instead of the whole APK, builds the new APK from the one
  already installed, checks it (size + SHA-256) and installs it. If anything is wrong it logs the reason and downloads the
  whole APK instead; an unchecked file is never installed.
- **Smaller APK**: the release is built for 64-bit phones (`arm64-v8a`) only. Same signing key as before.
- **Release workflow**: new steps make bsdiff patches from the last 2 published APKs (skipped over 80% of the APK, never
  fails the build) and write `version.json` + `patches.json`; the release is created as a draft and made public only when
  all files are attached.
- **Background download that resumes**: foreground service with a progress notification and Pause; continues after a lost
  connection or app restart (HTTP Range); asks before using mobile data.
- **Update page** (Settings > App updates): installed / new version, notes, size to download (the patch size when a patch
  is used), progress, Pause / Resume, Install, link to the GitHub releases page, repository and token kept on the phone.
- Tests: patch apply (made by the real maker), patch refused on a wrong base, hash mismatch falls back to the whole APK,
  version.json parsing, and resume with HTTP Range.
- The first release with patches is the one after this; 1.5.0 itself is a whole download (older releases are universal APKs).

---

# Booky — change report (Quran reader redesign)

- **Mushaf paper look**: warm cream page, dark ink, gold banners and ayah rings. Three looks (menu → المظهر): ورقي / أبيض / ليلي.
- **Flowing text**: ayat now run together and justified like a mushaf page, no more one-ayah-per-row gaps or lonely ayah numbers. Tap an ayah to open its actions.
- **Floating rounded player** with vector icons (the old emoji buttons are gone), round play button, ayah title and reciter.
- **Bottom sheets** instead of plain dialogs: an icon grid for ayah actions (play, range, repeat, tafsir, bookmark, note, copy, khatma) and a clean menu list.
- **Page view** turns with a soft fade/tilt as you swipe.

- Build fix in the bottom-sheet helper (name clash in a click handler).

---

# Booky — change report (Quran search + home card + page view)

- **Build fix**: the page-view switch clashed with a property setter on the JVM (`setPageMode`); renamed.
- **Name**: the app is now Booky everywhere you see it (app name, update texts, APK file name `Booky-<version>-build<n>.apk`, wizard, README). Internal code names and the GitHub repo name are unchanged.
- **No more release-note question**: the wizard reads `RELEASE-NOTES.txt` (written for you with each update zip). Put `[required]` in that file to force every phone to update.
- **Fixed the search inside the Quran reader**: it only understood references (`2:255`) and said "لم أفهم المرجع" for words. Now one box does both: a reference jumps there, a word shows the matching ayat (up to 500) with the words coloured; tap a result to jump, and the words stay coloured in the text (menu → إزالة التمييز).
- Word colouring also works on the Quran home search, and finds "الصلاة" inside the Uthmani spelling "ٱلصَّلَوٰةَ".
- **Quran card at the top of the library**: where you stopped, today's khatma wird, and a "تابع" button.
- **Mushaf page view** (reader menu → عرض المصحف): 604 pages, swipe like the printed mushaf, tap any ayah for its actions; progress, khatma, recitation highlight and search colouring all work in both views.

---

# Booky — change report (Quran update)

- **New Quran section** (home menu → 📖 القرآن الكريم), fully offline text:
  - Uthmani text (Tanzil 1.1, verified letter-for-letter against the King Fahd Complex text) in the Amiri Quran font; basmala headers, juz / rub' markers, sajda marks, Madani page numbers.
  - Search without diacritics (plain spelling index), whole-word option; or type a reference: `البقرة 255`, `2:255`, `يس`, `صفحة 50`.
  - Tafsir Muyassar for every ayah (next/previous inside the tafsir), plus a short intro (name and aims) for every surah.
  - **Recitation** with 10 reciters (everyayah.com, one file per ayah): play from any ayah, any range across surahs, repeat each ayah N times and the range N times or forever. Background and lock-screen playback (Media3 1.11.1 MediaSessionService). The recited ayah is highlighted and followed. Everything heard is kept for offline listening; "download surah" saves a whole surah.
  - **Progress**: last position (saved while reading and while listening), bookmarks (long-press an ayah), notes per ayah, khatma plan (3–90 days or custom) with today's wird, behind/ahead, finished-khatma count. Synced across devices via Firebase (`kitaab/<user>/quran`, merged, nothing lost).
- The app-wide font setting no longer replaces the Quran font.
- New unit tests: `QuranIndexTest` (structure, references, search, assets), `QuranStateTest` (merge, khatma).

---

# Booky — change report (Read aloud update)

- **Read aloud**: Arabic voice on a book's OCR text. Menu → *Read aloud*. Text comes from `tools/ocr/ocr-book.bat` (Indra OCR on the PC) as `<book>.ocr.json` in the book's Drive folder. Page text is cleaned (page numbers, footnote markers, stray digits, dot runs), cut into sentences, spoken one at a time; pages turn by themselves, and turning a page by hand moves the voice. Floating player: previous / play-pause / next sentence, speed, stop. Footnotes are not read.
- Reading pauses when you leave the reader (no background playback yet).
- Manifest: added the text-to-speech `<queries>` entry (needed on Android 11+); removed the unused READ_EXTERNAL_STORAGE permission (files are picked with the system picker).
- R8: keep rules for the book-text model.
- New unit tests: `ArabicTextCleanerTest`, `OcrBookTest`.

---

# Booky — change report

This zip is the **complete project**. Build outputs (`build/`, `.gradle/`) are left out; Android Studio regenerates them.

**53 new · 33 modified · 39 untouched · 0 deleted**

## Verification performed

| Check | Result |
|---|---|
| Sync-rule unit tests (`./gradlew testDebugUnitTest`) | 18 / 18 pass |
| Live checks on real code: crop, curl geometry, Arabic mapping, titles, brightness | 19 / 19 pass |
| Live checks: smart shelves rules, reminder timing (incl. month rollover) | 12 / 12 pass |
| Backup ↔ restore field round-trip | All fields match |
| DB migrations 3→4→5→6 on a real SQLite v3 database | Pass — data kept, duplicates removed |
| Kotlin syntax (all files) / XML / resources / view bindings | Pass |
| Android APIs vs minSdk 26 | Pass (1 earlier issue fixed) |
| Full APK build | **Not possible here** (Android SDK blocked) — run a Gradle build first |

## New files

- `app/proguard-rules.pro` — R8 keep rules (file was missing)
- `app/src/main/baseline-prof.txt` — Startup baseline profile
- `app/src/main/java/com/pdfreader/app/data/backup/BackupManager.kt` — Backup to Drive (keeps 8) + merge-safe restore
- `app/src/main/java/com/pdfreader/app/data/local/HighlightDao.kt`
- `app/src/main/java/com/pdfreader/app/data/local/SyncEventDao.kt`
- `app/src/main/java/com/pdfreader/app/data/model/Highlight.kt`
- `app/src/main/java/com/pdfreader/app/data/model/SyncEvent.kt`
- `app/src/main/java/com/pdfreader/app/data/sync/DriveStore.kt` — Drive file operations + modified-time cache
- `app/src/main/java/com/pdfreader/app/data/sync/SyncMerge.kt` — Pure sync conflict rules (unit-tested)
- `app/src/main/java/com/pdfreader/app/sync/NetworkMonitor.kt` — Validated-internet monitor; sync when back online
- `app/src/main/java/com/pdfreader/app/ui/finished/FinishedShelfActivity.kt` — Finished bookcase + Year in books
- `app/src/main/java/com/pdfreader/app/ui/home/CoverRowAdapter.kt`
- `app/src/main/java/com/pdfreader/app/ui/home/GoalRingView.kt` — Daily goal ring on Home
- `app/src/main/java/com/pdfreader/app/ui/reader/BrightnessController.kt` — Perceptual brightness, extra dim, HUD
- `app/src/main/java/com/pdfreader/app/ui/reader/CropDetector.kt` — Margin detection + crop zoom maths
- `app/src/main/java/com/pdfreader/app/ui/reader/HighlightDrawView.kt` — Highlighter drag overlay
- `app/src/main/java/com/pdfreader/app/ui/reader/PageBitmapCache.kt` — Page images for the curl (crop-aware)
- `app/src/main/java/com/pdfreader/app/ui/reader/PageCurlLayout.kt` — Finger-following page curl + brightness edge gesture
- `app/src/main/java/com/pdfreader/app/ui/reader/PinMarkerView.kt` — Ribbon / line / band marker with animations
- `app/src/main/java/com/pdfreader/app/ui/reader/SeekPreviewRenderer.kt` — Seekbar page thumbnails
- `app/src/main/java/com/pdfreader/app/widget/ReadingWidget.kt` — Home-screen widget
- `app/src/main/java/com/pdfreader/app/worker/DownloadWorker.kt` — Background downloads with progress / Wi-Fi only
- `app/src/main/java/com/pdfreader/app/worker/GoalReminderWorker.kt` — Daily goal reminder notification
- `app/src/main/res/anim/hold_home.xml`
- `app/src/main/res/anim/item_fade_up.xml`
- `app/src/main/res/anim/layout_fade_up.xml`
- `app/src/main/res/anim/reader_exit.xml`
- `app/src/main/res/drawable/bg_badge_done.xml`
- `app/src/main/res/drawable/bg_badge_ok.xml`
- `app/src/main/res/drawable/bg_cover_scrim.xml`
- `app/src/main/res/drawable/bg_header.xml`
- `app/src/main/res/drawable/bg_hero.xml`
- `app/src/main/res/drawable/bg_hud.xml`
- `app/src/main/res/drawable/bg_hud_track.xml`
- `app/src/main/res/drawable/bg_pill.xml`
- `app/src/main/res/drawable/bg_reader_bottom.xml`
- `app/src/main/res/drawable/bg_reader_top.xml`
- `app/src/main/res/drawable/bg_search.xml`
- `app/src/main/res/drawable/bg_skeleton.xml`
- `app/src/main/res/drawable/bg_spine.xml`
- `app/src/main/res/drawable/bg_widget.xml`
- `app/src/main/res/drawable/ic_palette.xml`
- `app/src/main/res/drawable/ic_tune.xml`
- `app/src/main/res/layout/activity_finished_shelf.xml`
- `app/src/main/res/layout/item_book_cover.xml`
- `app/src/main/res/layout/item_menu_row.xml`
- `app/src/main/res/layout/item_menu_tile.xml`
- `app/src/main/res/layout/item_shelf_book.xml`
- `app/src/main/res/layout/sheet_reader_menu.xml`
- `app/src/main/res/layout/widget_reading.xml` — Widget layout
- `app/src/main/res/values-night/colors.xml`
- `app/src/main/res/xml/widget_reading_info.xml` — Widget definition
- `app/src/test/java/com/pdfreader/app/data/sync/SyncMergeTest.kt` — 18 unit tests for the sync rules

## Modified files

- `app/build.gradle.kts` — shrinkResources, profileinstaller, unit tests
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/pdfreader/app/KitaabApplication.kt` — App-wide sync triggers, weekly auto-backup, reminder schedule
- `app/src/main/java/com/pdfreader/app/data/local/AppDatabase.kt` — DB v6 + migrations 3→4, 4→5, 5→6 (destructive fallback removed)
- `app/src/main/java/com/pdfreader/app/data/local/BookCategoryDao.kt`
- `app/src/main/java/com/pdfreader/app/data/local/BookmarkDao.kt`
- `app/src/main/java/com/pdfreader/app/data/local/ProgressDao.kt`
- `app/src/main/java/com/pdfreader/app/data/model/Book.kt`
- `app/src/main/java/com/pdfreader/app/data/model/Bookmark.kt`
- `app/src/main/java/com/pdfreader/app/data/model/ReadingProgress.kt`
- `app/src/main/java/com/pdfreader/app/data/repository/DriveRepository.kt`
- `app/src/main/java/com/pdfreader/app/data/repository/ProgressRepository.kt` — Sync engine: one lock, push-then-pull, read-merge-write, field-level merge, bookmark/highlight sync, history, other-device signal
- `app/src/main/java/com/pdfreader/app/sync/FirebaseSyncManager.kt`
- `app/src/main/java/com/pdfreader/app/ui/home/BookAdapter.kt`
- `app/src/main/java/com/pdfreader/app/ui/home/HomeActivity.kt` — Home redesign, smart shelves, goal ring & reminder, backup/restore, downloads, other-device prompt, cover transition, widget open
- `app/src/main/java/com/pdfreader/app/ui/reader/BookmarkAdapter.kt`
- `app/src/main/java/com/pdfreader/app/ui/reader/ReaderActivity.kt` — Reader: checkpoints, marker, finished, curl, Arabic order, crop, brightness, immersive, seek preview, options sheet, highlights, daily page count
- `app/src/main/java/com/pdfreader/app/ui/settings/SettingsActivity.kt`
- `app/src/main/java/com/pdfreader/app/ui/stats/StatsActivity.kt`
- `app/src/main/java/com/pdfreader/app/ui/stats/SyncLogActivity.kt` — Sync History screen
- `app/src/main/java/com/pdfreader/app/utils/PreferenceManager.kt`
- `app/src/main/java/com/pdfreader/app/worker/SyncPullWorker.kt`
- `app/src/main/java/com/pdfreader/app/worker/SyncWorker.kt`
- `app/src/main/res/layout/activity_home.xml`
- `app/src/main/res/layout/activity_reader.xml`
- `app/src/main/res/layout/activity_settings.xml`
- `app/src/main/res/layout/item_book.xml`
- `app/src/main/res/menu/menu_home.xml`
- `app/src/main/res/menu/menu_reader.xml`
- `app/src/main/res/values/colors.xml`
- `app/src/main/res/values/dimens.xml`
- `app/src/main/res/values/strings.xml`
- `app/src/main/res/values/themes.xml`

## Untouched files

- `.gitignore`
- `app/google-services.json`
- `app/settings.gradle.kts`
- `app/src/main/java/com/pdfreader/app/data/model/BookCategory.kt`
- `app/src/main/java/com/pdfreader/app/data/model/ReadingTheme.kt`
- `app/src/main/java/com/pdfreader/app/ui/auth/LoginActivity.kt`
- `app/src/main/java/com/pdfreader/app/ui/shelves/ShelfDetailActivity.kt`
- `app/src/main/java/com/pdfreader/app/ui/shelves/ShelvesActivity.kt`
- `app/src/main/java/com/pdfreader/app/ui/stats/HeatmapActivity.kt`
- `app/src/main/java/com/pdfreader/app/utils/WakeLockManager.kt`
- `app/src/main/res/drawable/ic_bookmark_filled.xml`
- `app/src/main/res/drawable/ic_bookmark_outline.xml`
- `app/src/main/res/drawable/ic_launcher_background.xml`
- `app/src/main/res/drawable/ic_launcher_foreground.xml`
- `app/src/main/res/drawable/ic_launcher_monochrome.xml`
- `app/src/main/res/drawable/ic_pdf_placeholder.xml`
- `app/src/main/res/drawable/pin_indicator.xml`
- `app/src/main/res/layout/activity_heatmap.xml`
- `app/src/main/res/layout/activity_login.xml`
- `app/src/main/res/layout/activity_shelf_detail.xml`
- `app/src/main/res/layout/activity_shelves.xml`
- `app/src/main/res/layout/activity_stats.xml`
- `app/src/main/res/layout/activity_sync_log.xml`
- `app/src/main/res/layout/bottom_sheet_book_details.xml`
- `app/src/main/res/layout/item_bookmark.xml`
- `app/src/main/res/layout/item_shelf.xml`
- `app/src/main/res/layout/item_sync_log.xml`
- `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`
- `app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml`
- `build.gradle.kts`
- `gradle.properties`
- `gradle/gradle-daemon-jvm.properties`
- `gradle/libs.versions.toml`
- `gradle/wrapper/gradle-wrapper.jar`
- `gradle/wrapper/gradle-wrapper.properties`
- `gradlew`
- `gradlew.bat`
- `local.properties`
- `settings.gradle.kts`
