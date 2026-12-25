package com.pdfreader.app.prayer

import android.app.Activity
import android.os.Bundle
import com.pdfreader.app.ui.settings.SettingsActivity

/** The prayer settings are sections of the one Settings page now (see [PrayerSettings]); this only leads an old link there. */
class PrayerSettingsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SettingsActivity.open(this, SettingsActivity.TIMES)
        finish()
    }
}
