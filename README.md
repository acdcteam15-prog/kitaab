# Booky

Android PDF reader with cross-device reading sync (Google Drive + Firebase).

**Build and updates:** GitHub Actions builds, tests and signs the app and publishes it to GitHub Releases.
The app updates itself from inside (Settings > App updates). To build, double-click `START-HERE.bat` or
`Rebuild-APK.bat` - see [SETUP.md](SETUP.md). No Android Studio or command line is needed.

- Version name: `version.properties`. Version code: `VERSION_CODE_OFFSET` + the GitHub run number.
- Workflows: `.github/workflows/build.yml` (tests + debug APK) and `release.yml` (signed release).
- Release notes containing `[required]` make the update required on every phone.

## Widgets, azkar and memorisation (since 1.14.0)

Eight home-screen widgets in all (next prayer, prayer list, streak, ayah of the day, library shelf, plus the earlier prayer, continue-reading and Quran mark),
an offline azkar screen with optional reminders, and a memorisation mode for the Quran. Details in CHANGES.md.

## Ramadan, tafsir and tones (since 1.13.0)

Ramadan mode with imsak, suhoor and iftar (Prayer settings), a Tafsir screen with nine sources (Muyassar built in, the rest from a one-time 214 MB in-app
download, verified and kept in private storage; source: Tafsir Center for Quranic Studies, tafsir.net, CC BY 4.0), and eleven alert tones plus the phone's own notification sounds. Details in CHANGES.md.

## Look and feel (since 1.12.0)
One theme for every screen. Choose light / dark / follow the phone and the colour palette in **Appearance** (library menu, Settings, or «المظهر» in the
Quran reader). The default palette is **Booky**. Colours live in `res/values/themes_palettes.xml` (day) and `res/values-night/themes_palettes.xml` (night);
the Quran and prayer screens read the same attributes through `QuranThemes.current()`. Icons are generated outline vectors (thin stroke, faint shadow
above and below). Settings and Reading stats are built in code with the same rounded cards as the Quran and prayer screens.

## Readings (since 1.9.0)

Hafs, Warsh, Qalun, Al-Duri and Shu'ba. Each non-Hafs reading has its own printed pages, text and font (`assets/quran/readings`,
built by `tools/quran/build_readings.py`); the khitma mark stays in Hafs numbering and is converted. Recitation: Warsh, Qalun, Shu'ba
(per-surah files sliced by QUD verse timings, downloaded on first use). Al-Duri: text only.

## Prayer times (since 1.10.0)

Offline calculation (UAE official method matched to the Abu Dhabi table, plus other methods), GPS or city, alerts with adhan, reminder before, silent mode after, Qibla compass, month table and a widget. Open it from the card on the main page, then ⚙ for the settings. To match another printed table use «مطابقة جدول». Code: `prayer/` (`PrayerCalc` is pure Kotlin and unit-tested).

## Full screen (since 1.8.1)

Double tap anywhere toggles full screen. While a recitation plays, the player shows over the page, see-through. Full screen ends with a double tap or the Back button. The page's top line (surah, page number, Juz') uses the camera band in full screen.

## Khitma progress (since 1.8.0)

One progress mark through the Quran (ayah actions → تقدم الختمة). When it reaches the last ayah the khitma goes into the history table
(Quran home → الختمات) with days, time spent and averages. Reading time counts only while you touch the screen or listen.

## Quran marks and full screen (since 1.7.0)

(The colour marks of 1.7.0 were replaced by the progress mark in 1.8.0; full screen, the continue card and the widget stay.)

Marks have 4 colours and are shown on the page (tint, ring, ribbon). Menu → العلامات lists them. Full screen: menu, double tap, or
tap the margin; Back shows the bars first. «تابع من العلامة» on the main screen and the Quran mark widget open the mushaf at the mark
you touched last.

## Quran page view (since 1.6.0)

The Quran reader shows a whole printed 15-line page on one screen. `app/src/main/assets/quran/pages.txt` holds the line
layout and is built by `tools/quran/build_pages.py` from the `quran-qcf4` package (MIT licence for its page data, by
Mohamad Hajj Rabee; the fonts of that package are not used). Menu: turn style (swipe or scroll), text size and line spacing,
keep screen on, hide bars. Tap the page margin to hide or show the bars.

## Small updates (since 1.5.0)

Booky updates itself like AIy: the phone downloads a **small patch (a few MB)** from GitHub instead of the whole APK,
builds the new APK from the one already installed, checks it, and installs it.

1. **Size:** the release APK is built for 64-bit phones only (`arm64-v8a`). It is signed with the same fixed key as always.
2. **Publishing:** every build is a GitHub Release of this repository holding the APK, its `.sha256`, `version.json`,
   `patches.json` and the patches. `version.json` is `{versionName, build, apk, sha256, size, minBuild, date, notes,
   patches: [{from, url, sha256, size, baseSha256, baseSize}]}`. `[required]` in the release notes sets `minBuild`.
3. **Patches:** after the build, `.github/scripts/make_patches.py` downloads the last 2 published APKs, checks their
   SHA-256 against what was published, and makes a bsdiff patch from each to the new APK in AIy's format
   (`"AIYD1\n"`, new size as int64 LE, zlib stream of x,y,z records). A patch over 80% of the APK is skipped. The step is
   `continue-on-error`: it can never fail the build.
4. **Phone:** `version.json` is read; the patch whose `from` equals the installed build is used only when the installed
   APK's SHA-256 equals `baseSha256`. It is applied in 64 KB pieces (`update/Delta.kt`), then size and SHA-256 are checked.
   Anything wrong (broken patch, wrong base, hash mismatch) is logged and the whole APK is downloaded instead.
   An unchecked file is never installed (`update/UpdateFlow.kt`).
5. **Background and resume:** the download runs in a foreground service with a progress notification and a Pause button
   (`update/UpdateEngine.kt`, `UpdateDownloadService.kt`), continues after a lost connection or an app restart (HTTP
   Range, `update/HttpUpdateNet.kt`) and never starts on mobile data without asking. The notification stays while any
   task still needs it.
6. **Update page:** Settings > App updates shows the installed and new version, the notes, the size to download (the
   patch size when a patch is used), progress, Pause / Resume and Install. It links to the GitHub releases page; the
   repository (`owner/name`) and the GitHub token are saved on the phone.

The first update that has patches is the one after 1.5.0: 1.4.0 and older releases were universal APKs, so 1.5.0 itself is
a whole download. Tests: `DeltaTest`, `UpdateFlowTest`, `VersionJsonTest`, `HttpResumeTest` (run by `testDebugUnitTest`).



## Language
Settings → Appearance → Language switches the whole app between Arabic and English (or follows the phone). UI text uses `L.t(en, ar)` in Kotlin and `values-ar` resources.

- Azkar section: card texts in `app/src/main/assets/azkar/*.json`; the PDF guides (prayer, Hajj, Umrah) live in `guides/` and are uploaded once to a separate `guides` pre-release by `release.yml`.
