package com.pdfreader.app.prayer

import com.pdfreader.app.ui.base.L

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.ui.base.BaseActivity
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Qibla compass: a dial that turns with the phone, the Kaaba marker at the qibla bearing, green when you face it. */
class PrayerQiblaActivity : BaseActivity(), SensorEventListener {

    override val autoBars get() = false
    private lateinit var th: QTheme
    private lateinit var dial: CompassView
    private lateinit var info: TextView
    private lateinit var hint: TextView
    private var sm: SensorManager? = null
    private var declination = 0f
    private var bearing = 0f
    private var azimuth = Float.NaN
    private var aligned = false
    private var accuracy = SensorManager.SENSOR_STATUS_ACCURACY_HIGH
    private val rot = FloatArray(9); private val ori = FloatArray(3)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        th = QuranThemes.current(this)
        val st = PrayerStore(this)
        PrayerUi.themeWindow(this, th)
        bearing = PrayerCalc.qibla(st.lat, st.lng).toFloat()
        declination = GeomagneticField(st.lat.toFloat(), st.lng.toFloat(), 0f, System.currentTimeMillis()).declination
        val root = PrayerUi.root(this, th)
        root.addView(PrayerUi.topBar(this, th, L.t("Qibla direction", "اتجاه القبلة"), { finish() }))
        root.addView(PrayerUi.text(this, st.placeLabel, 14f, th.inkSoft).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER })
        dial = CompassView(this, th, bearing)
        root.addView(dial, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { setMargins(PrayerUi.dp(this@PrayerQiblaActivity, 24), PrayerUi.dp(this@PrayerQiblaActivity, 8), PrayerUi.dp(this@PrayerQiblaActivity, 24), 0) })
        info = PrayerUi.text(this, "", 18f, th.ink, true).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER }
        hint = PrayerUi.text(this, "", 13f, th.inkSoft).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; setPadding(PrayerUi.dp(context, 24), PrayerUi.dp(context, 4), PrayerUi.dp(context, 24), PrayerUi.dp(context, 24)) }
        root.addView(info); root.addView(hint)
        setContentView(root)
        val km = PrayerCalc.kaabaKm(st.lat, st.lng)
        info.text = L.t("Qibla ${"%.0f".format(bearing)}° from north · ${"%,.0f".format(km)} km", "القبلة ${PrayerUi.ar("%.0f".format(bearing))}° من الشمال · ${PrayerUi.ar("%,.0f".format(km))} كم")
        hint.text = L.t("Hold the phone flat and turn until the gold arrow points up", "ضع الهاتف أفقيًا وأدِر جسمك حتى يتطابق السهم الذهبي مع الأعلى")
    }

    override fun onResume() {
        super.onResume()
        sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val s = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (s == null) hint.text = L.t("This phone has no compass sensor. The Qibla is ${"%.0f".format(bearing)}° from north (use an outside compass).", "هذا الهاتف لا يملك حساس البوصلة. اتجاه القبلة ${PrayerUi.ar("%.0f".format(bearing))}° من الشمال (استعمل بوصلة خارجية).")
        else sm?.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
    }

    override fun onPause() { sm?.unregisterListener(this); super.onPause() }

    override fun onAccuracyChanged(sensor: Sensor?, a: Int) { accuracy = a }

    override fun onSensorChanged(e: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rot, e.values)
        SensorManager.getOrientation(rot, ori)
        val az = ((Math.toDegrees(ori[0].toDouble()).toFloat() + declination) + 360f) % 360f
        // smooth over the 0/360 jump
        azimuth = if (azimuth.isNaN()) az else {
            var d = az - azimuth
            while (d > 180f) d -= 360f
            while (d < -180f) d += 360f
            (azimuth + d * 0.18f + 360f) % 360f
        }
        dial.heading = azimuth
        var diff = bearing - azimuth
        while (diff > 180f) diff -= 360f
        while (diff < -180f) diff += 360f
        val now = abs(diff) < 3f
        if (now && !aligned) buzz()
        aligned = now; dial.aligned = now
        dial.invalidate()
        hint.text = when {
            now -> L.t("You are facing the Qibla", "أنت تواجه القبلة")
            accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW -> L.t("The sensor is not accurate: move the phone in a figure 8 and keep away from metal and magnets", "الحساس غير دقيق: حرّك الهاتف على شكل ٨ وابتعد عن المعادن والمغناطيس")
            diff > 0 -> L.t("Turn the phone ${"%.0f".format(abs(diff))}° to the right", "أدِر الهاتف ${PrayerUi.ar("%.0f".format(abs(diff)))}° إلى اليمين")
            else -> L.t("Turn the phone ${"%.0f".format(abs(diff))}° to the left", "أدِر الهاتف ${PrayerUi.ar("%.0f".format(abs(diff)))}° إلى اليسار")
        }
    }

    @Suppress("DEPRECATION")
    private fun buzz() {
        val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (android.os.Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE)) else v.vibrate(60)
    }

    private class CompassView(ctx: Context, private val th: QTheme, private val qibla: Float) : View(ctx) {
        var heading = 0f
        var aligned = false
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val d = ctx.resources.displayMetrics.density

        override fun onDraw(c: Canvas) {
            val cx = width / 2f; val cy = height / 2f
            val r = minOf(width, height) / 2f - 14 * d
            p.style = Paint.Style.FILL; p.color = th.surface; c.drawCircle(cx, cy, r, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.color = if (aligned) th.accent else (th.inkSoft and 0x00FFFFFF) or 0x66000000
            c.drawCircle(cx, cy, r, p)
            c.save(); c.rotate(-heading, cx, cy)            // the dial: north stays north while the phone turns
            p.strokeWidth = 1.5f * d
            for (i in 0 until 72) {
                val a = Math.toRadians(i * 5.0)
                val long = i % 6 == 0
                val r1 = r - (if (long) 16 else 8) * d
                p.color = if (long) th.ink else (th.inkSoft and 0x00FFFFFF) or 0x88000000.toInt()
                c.drawLine(cx + (r * sin(a)).toFloat(), cy - (r * cos(a)).toFloat(), cx + (r1 * sin(a)).toFloat(), cy - (r1 * cos(a)).toFloat(), p)
            }
            p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER; p.textSize = 17 * d; p.color = th.ink; p.isFakeBoldText = true
            for ((label, deg) in listOf("N" to 0.0, "E" to 90.0, "S" to 180.0, "W" to 270.0)) {
                val a = Math.toRadians(deg); val rr = r - 34 * d
                c.drawText(label, cx + (rr * sin(a)).toFloat(), cy - (rr * cos(a)).toFloat() + 6 * d, p)
            }
            // the Kaaba marker on the dial at the qibla bearing
            val a = Math.toRadians(qibla.toDouble()); val rk = r - 62 * d
            val kx = cx + (rk * sin(a)).toFloat(); val ky = cy - (rk * cos(a)).toFloat()
            p.color = th.accent; c.drawCircle(kx, ky, 18 * d, p)
            p.color = th.onAccent; p.textSize = 16 * d; c.drawText("🕋", kx, ky + 6 * d, p)
            c.drawLine(cx, cy, kx, ky, p.apply { color = (th.accent and 0x00FFFFFF) or 0x55000000; strokeWidth = 2 * d; style = Paint.Style.STROKE })
            c.restore()
            // the fixed pointer at the top: the way the phone faces
            val tri = Path().apply { moveTo(cx, cy - r + 4 * d); lineTo(cx - 10 * d, cy - r + 26 * d); lineTo(cx + 10 * d, cy - r + 26 * d); close() }
            p.style = Paint.Style.FILL; p.color = if (aligned) th.accent else th.ink; c.drawPath(tri, p)
            p.color = th.accent; c.drawCircle(cx, cy, 6 * d, p)
        }
    }
}
