# Booky 1.45.0 — changeable iqama, lock-screen countdown, "match official" button

- **Iqama.** `PrayerStore.iqama(p)` / `setIqama` / `resetIqama` (0-90 min, defaults `DEFAULT_IQAMA` = 25, 0, 20, 20, 8, 20). Prayer settings > Calculation > "Iqama minutes" (`chooseIqama`). The month-table day sheet (`PrayerMonthActivity.iqamaGap`) and the countdown notification read it.
- **Lock-screen countdown.** New `PrayerCountdown`: ongoing, silent, `VISIBILITY_PUBLIC` notification (channel `prayer_countdown`, id 7190) using a count-down chronometer (`setWhen(next)`, `setChronometerCountDown`), so the system ticks it without the app. Replaced by `PrayerScheduler.fire` at every TIME event and by `PrayerScheduler.schedule`. Off by default: `PrayerStore.lockCountdown`, toggled in prayer settings.
- **Match official.** Last item of "Adjust minutes per prayer" (`matchOfficial`): when `PrayerCalc.isOfficial` is true for today it zeroes all extra minutes and says the table is used until `UaeOfficialTable.range().second`; otherwise it explains the table covers the Abu Dhabi area with the UAE method.
- Not compiled or run here.

