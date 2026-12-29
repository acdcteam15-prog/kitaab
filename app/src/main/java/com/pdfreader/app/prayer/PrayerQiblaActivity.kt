package com.pdfreader.app.prayer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.ui.base.BaseActivity
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.TextStyle
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

/**
 * The Qibla compass, see [QiblaDial] for the picture. Under it: the bearing, and where the sun or the moon stands from the Qibla,
 * to check the phone's compass with the real sky. On a phone without a compass the dial is turned by hand until its sun (or moon)
 * points at the real one; the mihrab and the Kaaba then show the Qibla just the same.
 */
class PrayerQiblaActivity : BaseActivity(), SensorEventListener {

    override val autoBars get() = false
    private lateinit var th: QTheme
    private lateinit var scene: QiblaScene
    private lateinit var dial: DialView
    private lateinit var hint: TextView
    private lateinit var skyLine: TextView
    private var sm: SensorManager? = null
    private var declination = 0f
    private var bearing = 0f
    private var azimuth = Float.NaN
    private var aligned = false
    private var byHand = false
    private var accuracy = SensorManager.SENSOR_STATUS_ACCURACY_HIGH
    private var lastStep = Int.MIN_VALUE
    private var lockMove: ValueAnimator? = null
    private var waveMove: ValueAnimator? = null
    private val rot = FloatArray(9); private val ori = FloatArray(3)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        th = QuranThemes.current(this)
        val st = PrayerStore(this)
        PrayerUi.themeWindow(this, th)
        val now = System.currentTimeMillis()
        bearing = PrayerCalc.qibla(st.lat, st.lng).toFloat()
        declination = GeomagneticField(st.lat.toFloat(), st.lng.toFloat(), 0f, now).declination
        scene = QiblaScene(bearing, Sky.sun(now, st.lat, st.lng), Sky.moon(now, st.lat, st.lng), Sky.moonLight(now).toFloat(),
            listOf(L.t("N", "ش"), L.t("E", "ق"), L.t("S", "ج"), L.t("W", "غ")))
        aligned = false

        val root = PrayerUi.root(this, th)
        fun px(v: Int) = PrayerUi.dp(this, v)
        fun middle(t: TextView) = t.apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER }
        root.addView(PrayerUi.topBar(this, th, L.t("Qibla direction", "اتجاه القبلة"), { finish() }))
        root.addView(middle(PrayerUi.text(this, st.placeLabel, 14f, th.inkSoft)))
        dial = DialView(this)
        root.addView(dial, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { setMargins(px(14), px(8), px(14), px(6)) })
        // two lines are kept free, so the dial does not jump when the hint gets longer
        hint = middle(PrayerUi.text(this, "", 15f, th.ink, true)).apply { minLines = 2; maxLines = 3; setPadding(px(24), px(4), px(24), px(10)) }
        root.addView(hint)

        val card = PrayerUi.card(this, th, 14, 20f)
        val km = PrayerCalc.kaabaKm(st.lat, st.lng)
        card.addView(middle(PrayerUi.text(this, L.t("Qibla ${"%.0f".format(bearing)}° from north · ${"%,.0f".format(km)} km to the Kaaba",
            "القبلة ${PrayerUi.ar("%.0f".format(bearing))}° من الشمال · ${PrayerUi.ar("%,.0f".format(km))} كم إلى الكعبة"), 14f, th.ink, true)))
        skyLine = middle(PrayerUi.text(this, skyText(), 12.5f, th.inkSoft)).apply { setPadding(0, px(4), 0, 0) }
        card.addView(skyLine)
        root.addView(card, LinearLayout.LayoutParams(-1, -2).apply { setMargins(px(16), 0, px(16), px(18)) })
        setContentView(root)
    }

    /** "When you face the Qibla the sun is 44° to your left": the check that needs no compass. */
    private fun skyText(): String {
        val sun = scene.sun.up
        val b = if (sun) scene.sun else if (scene.moon.up) scene.moon else
            return L.t("The sun and the moon are below the horizon now", "الشمس والقمر تحت الأفق الآن")
        val off = QiblaDial.turn(b.azimuth.toFloat() - bearing).roundToInt()
        val n = abs(off)
        return when {
            n <= 5 -> if (sun) L.t("Check: the sun is right in the direction of the Qibla now", "للتأكد: الشمس الآن في اتجاه القبلة تمامًا")
                else L.t("Check: the moon is right in the direction of the Qibla now", "للتأكد: القمر الآن في اتجاه القبلة تمامًا")
            n >= 175 -> if (sun) L.t("Check: facing the Qibla, the sun is right behind you", "للتأكد: عند استقبال القبلة تكون الشمس خلفك تمامًا")
                else L.t("Check: facing the Qibla, the moon is right behind you", "للتأكد: عند استقبال القبلة يكون القمر خلفك تمامًا")
            sun -> if (off > 0) L.t("Check: facing the Qibla, the sun is $n° to your right", "للتأكد: عند استقبال القبلة تكون الشمس عن يمينك بمقدار $n°")
                else L.t("Check: facing the Qibla, the sun is $n° to your left", "للتأكد: عند استقبال القبلة تكون الشمس عن يسارك بمقدار $n°")
            else -> if (off > 0) L.t("Check: facing the Qibla, the moon is $n° to your right", "للتأكد: عند استقبال القبلة يكون القمر عن يمينك بمقدار $n°")
                else L.t("Check: facing the Qibla, the moon is $n° to your left", "للتأكد: عند استقبال القبلة يكون القمر عن يسارك بمقدار $n°")
        }
    }

    override fun onResume() {
        super.onResume()
        val m = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sm = m
        val s = m.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        byHand = s == null
        if (s != null) m.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
        else {
            if (azimuth.isNaN()) azimuth = 0f
            show(azimuth, 0f)
        }
    }

    override fun onPause() { sm?.unregisterListener(this); super.onPause() }

    override fun onDestroy() { lockMove?.cancel(); waveMove?.cancel(); super.onDestroy() }

    override fun onAccuracyChanged(sensor: Sensor?, a: Int) { accuracy = a }

    override fun onSensorChanged(e: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rot, e.values)
        SensorManager.getOrientation(rot, ori)
        val az = ((Math.toDegrees(ori[0].toDouble()).toFloat() + declination) + 360f) % 360f
        // soft, also over the 0/360 jump
        azimuth = if (azimuth.isNaN()) az else (azimuth + QiblaDial.turn(az - azimuth) * 0.18f + 360f) % 360f
        // how far the screen is from looking straight up
        val tilt = Math.toDegrees(kotlin.math.acos(rot[8].toDouble().coerceIn(-1.0, 1.0))).toFloat()
        show(azimuth, tilt)
    }

    private fun show(heading: Float, tilt: Float) {
        val off = QiblaDial.turn(bearing - heading)
        val n = abs(off).roundToInt()
        // once found it is kept until the phone really turns away, so the star does not tremble at the edge
        val now = !byHand && abs(off) < if (aligned) 5f else 3f
        if (now != aligned) turned(now)
        scene.heading = heading
        scene.value = if (now) L.t("Qibla", "القبلة") else L.n("$n°")
        scene.word = if (now) "" else if (off > 0) L.t("right", "يمينًا") else L.t("left", "يسارًا")
        ticks(n)
        dial.invalidate()
        val words = when {
            byHand -> if (scene.sun.up) L.t("This phone has no compass. Turn the dial with your finger until its sun points at the real sun; the Kaaba then shows the Qibla.", "هذا الهاتف بلا بوصلة. أدِر القرص بإصبعك حتى تشير الشمس فيه إلى الشمس الحقيقية، فتدلّك الكعبة على القبلة.")
                else if (scene.moon.up) L.t("This phone has no compass. Turn the dial with your finger until its moon points at the real moon; the Kaaba then shows the Qibla.", "هذا الهاتف بلا بوصلة. أدِر القرص بإصبعك حتى يشير القمر فيه إلى القمر الحقيقي، فتدلّك الكعبة على القبلة.")
                else L.t("This phone has no compass. Turn the dial with your finger until its north points to the real north.", "هذا الهاتف بلا بوصلة. أدِر القرص بإصبعك حتى يشير حرف الشين إلى جهة الشمال الحقيقية.")
            tilt > 50f -> L.t("Hold the phone flat, like a plate", "اجعل الهاتف أفقيًا كأنه طبق")
            accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW -> L.t("Not accurate yet: move the phone in a figure 8, away from metal and magnets", "الحساس غير دقيق: حرّك الهاتف على شكل ٨ بعيدًا عن المعادن والمغناطيس")
            now -> L.t("You are facing the Qibla", "أنت تواجه القبلة")
            off > 0 -> L.t("Turn right until the Kaaba enters the mihrab", "استدر يمينًا حتى تدخل الكعبة المحراب")
            else -> L.t("Turn left until the Kaaba enters the mihrab", "استدر يسارًا حتى تدخل الكعبة المحراب")
        }
        if (hint.text.toString() != words) hint.text = words
    }

    /** The star comes together (or apart), and a ring of light runs out once. */
    private fun turned(on: Boolean) {
        aligned = on
        lockMove?.cancel()
        lockMove = ValueAnimator.ofFloat(scene.lock, if (on) 1f else 0f).apply {
            duration = if (on) 420 else 260; interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { scene.lock = it.animatedValue as Float; dial.invalidate() }
            start()
        }
        if (!on) return
        buzz(60, VibrationEffect.DEFAULT_AMPLITUDE)
        waveMove?.cancel()
        waveMove = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            addUpdateListener { scene.wave = it.animatedValue as Float; dial.invalidate() }
            start()
        }
    }

    /** Close to the Qibla the phone ticks at every fifth degree, so it can be found without looking. */
    private fun ticks(n: Int) {
        val step = n / 5
        if (!byHand && !aligned && n in 4..30 && lastStep != Int.MIN_VALUE && step < lastStep) buzz(10, 70)
        lastStep = step
    }

    @Suppress("DEPRECATION")
    private fun buzz(ms: Long, strength: Int) {
        val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        runCatching { v.vibrate(VibrationEffect.createOneShot(ms, strength)) }
    }

    private inner class DialView(ctx: Context) : View(ctx) {
        private val picture = QiblaDial(QiblaColors(th.ink, th.inkSoft, th.accent, th.onAccent, th.surface, th.id == "night"),
            resources.displayMetrics.density, TextStyle.face(ctx, true))
        private var from = 0f

        init { contentDescription = L.t("Qibla compass", "بوصلة القبلة") }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = picture.size(w, h)
        override fun onDraw(c: Canvas) = picture.draw(c, scene)

        /** Only on a phone without a compass: the finger turns the dial. */
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (!byHand) return super.onTouchEvent(e)
            val a = Math.toDegrees(atan2((e.x - width / 2f).toDouble(), (height / 2f - e.y).toDouble())).toFloat()
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { from = a; parent.requestDisallowInterceptTouchEvent(true) }
                MotionEvent.ACTION_MOVE -> { azimuth = (azimuth - QiblaDial.turn(a - from) + 720f) % 360f; from = a; show(azimuth, 0f) }
            }
            return true
        }
    }
}
