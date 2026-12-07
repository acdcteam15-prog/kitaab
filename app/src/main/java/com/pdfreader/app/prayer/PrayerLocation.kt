package com.pdfreader.app.prayer

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import java.util.TimeZone

/** The phone's position, with no extra library: the system location service, last known place first, then a fresh fix. */
object PrayerLocation {
    fun has(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** [onResult] runs once on the main thread: a location, or null when none could be found in 20 seconds. */
    @SuppressLint("MissingPermission")
    fun locate(ctx: Context, onResult: (Location?) -> Unit) {
        if (!has(ctx)) { onResult(null); return }
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).filter {
            runCatching { lm.isProviderEnabled(it) }.getOrDefault(false)
        }
        if (providers.isEmpty()) { onResult(null); return }
        var done = false
        val main = Handler(Looper.getMainLooper())
        val signals = ArrayList<CancellationSignal>()
        fun finish(l: Location?) {
            if (done) return
            done = true
            signals.forEach { runCatching { it.cancel() } }
            onResult(l)
        }
        // a fix from the last hour is good enough for prayer times (they change by seconds per 10 km)
        val recent = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .filter { System.currentTimeMillis() - it.time < 60 * 60_000L }.maxByOrNull { it.time }
        if (recent != null) { finish(recent); return }
        for (p in providers) {
            val sig = CancellationSignal(); signals += sig
            LocationManagerCompat.getCurrentLocation(lm, p, sig, ContextCompat.getMainExecutor(ctx)) { loc -> if (loc != null) finish(loc) }
        }
        main.postDelayed({ finish(null) }, 20_000L)
    }

    /** Apply a fix to the saved place: nearest listed city names it, the phone's own time zone is used. */
    fun apply(ctx: Context, loc: Location) {
        val st = PrayerStore(ctx)
        val city = PrayerCities.nearest(loc.latitude, loc.longitude)
        st.lat = loc.latitude; st.lng = loc.longitude
        st.tzId = TimeZone.getDefault().id
        st.placeName = "موقعي · ${city.ar}"
        val dlat = Math.toRadians(city.lat - loc.latitude); val dlng = Math.toRadians(city.lng - loc.longitude) * Math.cos(Math.toRadians(loc.latitude))
        val km = Math.sqrt(dlat * dlat + dlng * dlng) * 6371.0
        if (km < 150.0) st.methodId = city.method
    }
}
