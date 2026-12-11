package com.littyl.listenfor

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.*
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.RequiresApi
import kotlin.math.*
import kotlinx.coroutines.launch

/** The owner's choice to have the glow. It also needs "Display over other apps". */
internal const val ORB = "orb"

/** Set once the permission has been seen, so only a later removal is worth a reminder. */
internal const val ORB_GRANTED = "orb-granted"

/** When each impact of a visit landed, in ms after the first one. */
internal fun interface Rhythm {
    fun of(event: SoundEvent): LongArray
}

/**
 * Stands in until the knock reader reports each impact: one pulse for a knock tagged as single,
 * three even ones otherwise (more if the event counts more), and the two notes of a bell.
 */
internal val GuessedRhythm = Rhythm { event ->
    if (event.name == "Doorbell") longArrayOf(0, 430)
    else {
        val knocks = if (event.count == 1) 1 else event.count.coerceIn(3, 6)
        LongArray(knocks) { it * 270L }
    }
}

/** The one line to change when the visit read-out carries impact times. */
private val rhythm: Rhythm = GuessedRhythm

/** Cobalt for knocks, a clear aqua for the bell. */
internal class Hue(val core: Int, val mid: Int, val deep: Int)

internal val Cobalt = Hue(0xD3DFFF, 0x5B7FFF, 0x1A3FD0)
private val Aqua = Hue(0xD2FAFF, 0x33CDE6, 0x07699C)

private const val SLOTS = 6
internal const val FIRST_PULSE_MS = 300L
internal const val GATHER_MS = 1_500L
internal const val GATHER_FOR_MS = 620f
internal const val PILL_MS = 2_040L
private const val REPLAY_MS = 4_300L
private const val STAY_MS = 12_000L
private const val LEAVE_MS = 500f
private const val HEADS_UP_MS = 1_700L

/** Everything the light needs to draw one frame, in screen pixels and 0..1 strengths. */
internal class Frame {
    var time = 0f
    var bloom = 0f
    var gather = 0f
    var shape = 0f
    var halo = 0f
    var rim = 0f
    var size = 1f
    val ages = FloatArray(SLOTS) { -1f }
    var pillX = 0f
    var pillY = 0f
    var pillHalfW = 1f
    var pillHalfH = 1f
}

internal fun ease(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

/**
 * The alert over other apps, as one living thing: light blooms over the film, pulses once for each
 * knock, then gathers into a pill at the top that can be answered. It exists only while there is
 * something to show.
 *
 * The light's window never takes touches and stays at or below the opacity Android lets touches pass
 * through. Only the pill, a window of its own in the exact place the light settles, can be touched.
 */
internal class Orb(host: Context) {
    private val app = host.engine
    private val context: Context =
        if (Build.VERSION.SDK_INT >= 30)
            host
                .createDisplayContext(
                    host.getSystemService(DisplayManager::class.java)
                        .getDisplay(android.view.Display.DEFAULT_DISPLAY)
                )
                .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        else host
    private val windows = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density
    private var light: LightView? = null
    private var pill: PillView? = null
    private var shown: String? = null
    private var previewing = false
    private var ticking: Choreographer.FrameCallback? = null

    private fun dp(value: Float) = (value * density).roundToInt()

    /** Whether an alert posted now would be shown as light, so the notification can stay quiet. */
    fun willShow() = SessionService.running && allowed()

    /** Follow the active alert. Updates to the one already shown change nothing. */
    fun on(event: SoundEvent?) {
        if (event == null) {
            shown = null
            leave()
            return
        }
        if (event.id == shown) return
        shown = event.id
        previewing = false
        if (allowed()) show(event)
        else {
            Log.i(
                "ListenForOrb",
                "no glow: chosen=${app.preferences.getBoolean(ORB, false)} " +
                    "allowed=${Access.overlay(app)} ownScreens=${app.visibleActivities}",
            )
            clear()
        }
    }

    /** Settings' "Show me": the light and a pill, over our own screen. Nothing is paused or saved. */
    fun preview() {
        if (!Access.overlay(app)) return
        val event = SoundEvent("Knock", 3, id = "orb-preview-" + System.nanoTime(), confidence = .8f)
        shown = event.id
        previewing = true
        show(event)
    }

    private fun allowed() =
        app.preferences.getBoolean(ORB, false) &&
            Access.overlay(app) &&
            app.visibleActivities == 0 &&
            context.getSystemService(PowerManager::class.java).isInteractive &&
            !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun still() =
        Settings.Global.getFloat(
            app.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f

    private fun show(event: SoundEvent) {
        stop()
        removePill()
        val bell = event.name == "Doorbell"
        val window = light ?: addLight()
        if (window == null) {
            // The notification was posted quiet, so the buzz has to come from here.
            Haptics.rhythm(app, rhythm.of(event))
            return
        }
        window.dress(if (bell) Aqua else Cobalt, bell)
        val offsets = rhythm.of(event)
        val still = still()
        Log.i(
            "ListenForOrb",
            "show ${event.name} ${if (event.headsUp) "heads-up" else "alert"} " +
                "impacts=${offsets.joinToString(",")} " +
                "still=$still shader=${Build.VERSION.SDK_INT >= 33}",
        )
        val frame = window.frame
        frame.size = .92f + .2f * event.confidence.coerceIn(0f, 1f)
        frame.ages.fill(-1f)
        frame.gather = 0f
        frame.shape = 0f
        frame.halo = 0f
        if (event.headsUp) return breathe(window, still)
        val hue = if (bell) Aqua else Cobalt
        main.postDelayed({ Haptics.rhythm(app, offsets) }, if (still) 0 else FIRST_PULSE_MS)
        if (still) {
            frame.bloom = 0f
            frame.gather = 1f
            frame.halo = .75f
            frame.rim = .4f
            addPill(event, hue, window, false)
            window.invalidate()
            main.postDelayed({ leave() }, STAY_MS)
            return
        }
        val pulses =
            (offsets.map { FIRST_PULSE_MS + it } + offsets.map { REPLAY_MS + it }).take(SLOTS)
        var added = false
        var arrived = false
        run(window) { t ->
            val gather = ease((t - GATHER_MS) / GATHER_FOR_MS)
            val rise = ease(t / 450f)
            frame.gather = gather
            frame.bloom = rise * (1 - ease((t - GATHER_MS - 150) / 500f))
            // The drop forms out of the light, carries it up, and hands over to the pill.
            frame.shape = ease((t - GATHER_MS) / 220f) * (1 - ease((t - PILL_MS - 260) / 240f))
            frame.halo = .75f * gather
            frame.rim = rise * (1 - .62f * gather)
            pulses.forEachIndexed { i, at -> frame.ages[i] = if (t >= at) (t - at) / 1000f else -1f }
            if (!added && t >= GATHER_MS) {
                added = true
                addPill(event, hue, window, true)
            }
            if (!arrived && t >= PILL_MS) {
                arrived = true
                pill?.arrive()
            }
            t < STAY_MS
        }
        main.postDelayed({ leave() }, STAY_MS)
    }

    /** A maybe: one faint breath, and gone. */
    private fun breathe(window: LightView, still: Boolean) {
        val frame = window.frame
        if (still) {
            frame.bloom = .4f
            frame.rim = .25f
            window.invalidate()
        } else
            run(window) { t ->
                val breath = sin(PI * (t / HEADS_UP_MS).coerceIn(0f, 1f)).toFloat()
                frame.bloom = .5f * breath
                frame.rim = .35f * breath
                t < HEADS_UP_MS
            }
        main.postDelayed({ clear() }, HEADS_UP_MS + 60)
    }

    /** Draw a frame at every vsync, for as long as [step] says there is more. */
    private fun run(window: LightView, step: (Float) -> Boolean) {
        var start = 0L
        val callback =
            object : Choreographer.FrameCallback {
                override fun doFrame(now: Long) {
                    if (start == 0L) start = now
                    val t = (now - start) / 1_000_000f
                    window.frame.time = t / 1000f
                    val more = step(t)
                    window.invalidate()
                    if (more && ticking === this) Choreographer.getInstance().postFrameCallback(this)
                }
            }
        ticking = callback
        Choreographer.getInstance().postFrameCallback(callback)
    }

    private fun stop() {
        main.removeCallbacksAndMessages(null)
        ticking?.let { Choreographer.getInstance().removeFrameCallback(it) }
        ticking = null
    }

    private fun leave() {
        val window = light ?: return
        Log.i("ListenForOrb", "fade, alert ${if (shown == null) "over" else "still active"}")
        stop()
        pill?.let { old -> old.leave { if (pill === old) removePill() } }
        if (still()) return clear()
        val frame = window.frame
        val bloom = frame.bloom
        val halo = frame.halo
        val rim = frame.rim
        val shape = frame.shape
        val time = frame.time
        run(window) { t ->
            val left = 1 - ease(t / LEAVE_MS)
            frame.time = time + t / 1000f
            frame.bloom = bloom * left
            frame.halo = halo * left
            frame.rim = rim * left
            frame.shape = shape * left
            frame.ages.fill(-1f)
            t < LEAVE_MS
        }
        main.postDelayed({ clear() }, LEAVE_MS.toLong() + 60)
    }

    /** Take both windows away. Safe to call twice, and after Android has taken the permission. */
    fun clear() {
        stop()
        removePill()
        light?.let { remove(it) }
        light = null
    }

    private fun remove(view: View) {
        try {
            windows.removeViewImmediate(view)
        } catch (e: IllegalArgumentException) {
            Log.w("ListenForOrb", "window was already gone", e)
        }
    }

    private fun add(view: View, params: WindowManager.LayoutParams) =
        try {
            windows.addView(view, params)
            true
        } catch (e: RuntimeException) {
            // The permission can go at any moment. The notification and chime still happened.
            Log.w("ListenForOrb", "could not draw over other apps", e)
            Crashes.note(app, "orb", "window refused: ${e.javaClass.simpleName}")
            false
        }

    private fun params(width: Int, height: Int, touchable: Boolean) =
        WindowManager.LayoutParams(
                width,
                height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                    (if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
                PixelFormat.TRANSLUCENT,
            )
            .apply {
                gravity = Gravity.TOP or Gravity.LEFT
                if (Build.VERSION.SDK_INT >= 30) {
                    fitInsetsTypes = 0
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else if (Build.VERSION.SDK_INT >= 28)
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                // Above this, Android 12 and later swallow touches meant for the film.
                if (!touchable)
                    alpha =
                        if (Build.VERSION.SDK_INT >= 31)
                            app.getSystemService(InputManager::class.java)
                                .maximumObscuringOpacityForTouch
                        else .8f
            }

    private fun screen(): Point =
        if (Build.VERSION.SDK_INT >= 30)
            windows.currentWindowMetrics.bounds.let { Point(it.width(), it.height()) }
        else
            Point().also {
                @Suppress("DEPRECATION") windows.defaultDisplay.getRealSize(it)
            }

    private fun addLight(): LightView? {
        val size = screen()
        val view = LightView(context)
        view.turned = {
            val now = screen()
            val params = view.layoutParams as WindowManager.LayoutParams
            params.width = now.x
            params.height = now.y
            if (view.isAttachedToWindow) windows.updateViewLayout(view, params)
        }
        return if (add(view, params(size.x, size.y, false))) view.also { light = it } else null
    }

    private fun topInset(): Int {
        if (Build.VERSION.SDK_INT < 30) return dp(24f)
        return windows.currentWindowMetrics.windowInsets
            .getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()
            )
            .top
    }

    private fun addPill(
        event: SoundEvent,
        hue: Hue,
        window: LightView,
        hidden: Boolean,
    ) {
        if (event.id != shown) return
        val presenter = app.presenter
        val view = PillView(context, density)
        val note =
            when {
                previewing -> "Preview"
                !presenter.interrupted -> null
                app.preferences.getString("playback", "Pause + chime") ==
                    "Lower volume + chime" && !presenter.strongAlert -> "Lowered your volume"
                else -> "Paused your film"
            }
        view.words(event.headline, note, hue.mid)
        if (previewing) view.button("Close", true) { leave() }
        else if (presenter.interrupted) view.button("Resume", true) { presenter.answer() }
        else if (presenter.playing)
            view.button("Pause", true) {
                // A real pause key, so the film stays paused until the owner presses play.
                val audio = app.getSystemService(AudioManager::class.java)
                listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach {
                    audio.dispatchMediaKeyEvent(KeyEvent(it, KeyEvent.KEYCODE_MEDIA_PAUSE))
                }
                app.listening.answered()
                leave()
            }
        if (!previewing)
            view.button(rejectLabel(event.name, false), false) {
                app.scope.launch { app.feedback(event.id, "No") }
                presenter.answer()
            }
        view.swiped = { leave() }
        if (hidden) view.hide()
        val size = screen()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(size.x - dp(16f), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val width = view.measuredWidth
        val height = view.measuredHeight
        val params = params(width, height, true)
        params.x = (size.x - width) / 2
        params.y = topInset() + dp(10f)
        // The light gathers into exactly this rectangle.
        fun aim(left: Int, top: Int) {
            window.frame.pillX = left + width / 2f
            window.frame.pillY = top + height / 2f
            window.frame.pillHalfW = width / 2f
            window.frame.pillHalfH = height / 2f - dp(3f)
        }
        aim(params.x, params.y)
        if (!add(view, params)) return
        pill = view
        view.post {
            val at = IntArray(2)
            view.getLocationOnScreen(at)
            aim(at[0], at[1])
        }
        view.turned = {
            val now = screen()
            params.x = (now.x - width) / 2
            params.y = topInset() + dp(10f)
            if (view.isAttachedToWindow) windows.updateViewLayout(view, params)
            aim(params.x, params.y)
            window.invalidate()
        }
    }

    private fun removePill() {
        pill?.let { remove(it) }
        pill = null
    }
}

/**
 * The whole screen's light, drawn by one shader on Android 13 and later and by layered gradients
 * before that. It is rendered at half size and scaled up, since light has no fine detail.
 */
@SuppressLint("ViewConstructor")
internal class LightView(context: Context) : android.widget.FrameLayout(context) {
    val frame = Frame()
    var turned: () -> Unit = {}
    private val surface = Surface(context)

    init {
        addView(surface, LayoutParams(1, 1))
        surface.pivotX = 0f
        surface.pivotY = 0f
        surface.scaleX = 2f
        surface.scaleY = 2f
    }

    fun dress(hue: Hue, chime: Boolean) = surface.dress(hue, chime)

    override fun invalidate() {
        super.invalidate()
        // The constructor of View may invalidate before the child exists.
        @Suppress("SENSELESS_COMPARISON") if (surface != null) surface.invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val child = surface.layoutParams
        child.width = (w + 1) / 2
        child.height = (h + 1) / 2
        post { surface.requestLayout() }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        post { turned() }
    }

    private inner class Surface(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        private var shader: Any? = null
        private var hue = Cobalt
        private var chime = false

        // Rasterised once at the surface's own half size, then scaled, so a frame costs a quarter.
        init {
            setLayerType(LAYER_TYPE_HARDWARE, null)
        }

        fun dress(hue: Hue, chime: Boolean) {
            this.hue = hue
            this.chime = chime
        }

        override fun onDraw(canvas: Canvas) {
            if (Build.VERSION.SDK_INT >= 33) shade(canvas) else layers(canvas)
        }

        @RequiresApi(33)
        private fun shade(canvas: Canvas) {
            val light =
                shader as RuntimeShader? ?: RuntimeShader(LIGHT).also { shader = it }
            fun colour(name: String, value: Int) =
                light.setFloatUniform(
                    name,
                    Color.red(value) / 255f,
                    Color.green(value) / 255f,
                    Color.blue(value) / 255f,
                )
            light.setFloatUniform("uRes", width.toFloat(), height.toFloat())
            light.setFloatUniform("uTime", frame.time)
            light.setFloatUniform("uChime", if (chime) 1f else 0f)
            colour("uCore", hue.core)
            colour("uMid", hue.mid)
            colour("uDeep", hue.deep)
            light.setFloatUniform("uBloom", frame.bloom)
            light.setFloatUniform("uGather", frame.gather)
            light.setFloatUniform("uShape", frame.shape)
            light.setFloatUniform("uHalo", frame.halo)
            light.setFloatUniform("uRim", frame.rim)
            light.setFloatUniform("uSize", frame.size)
            light.setFloatUniform(
                "uPill",
                frame.pillX / 2,
                frame.pillY / 2,
                frame.pillHalfW / 2,
                frame.pillHalfH / 2,
            )
            light.setFloatUniform("uAges", frame.ages)
            paint.shader = light
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }

        private fun alpha(colour: Int, strength: Float) =
            ((strength.coerceIn(0f, 1f) * 255).roundToInt() shl 24) or colour

        /** Before Android 13: soft discs, rings, edges and the gathering shape, no noise. */
        private fun layers(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val unit = min(w, h)
            val g = frame.gather
            val x = w / 2 + (frame.pillX / 2 - w / 2) * g
            val y = h / 2 + (frame.pillY / 2 - h / 2) * g
            fun disc(cx: Float, cy: Float, radius: Float, colour: Int, strength: Float) {
                paint.style = Paint.Style.FILL
                paint.color = Color.BLACK
                paint.shader =
                    RadialGradient(
                        cx,
                        cy,
                        radius,
                        intArrayOf(alpha(colour, strength), alpha(colour, strength * .45f), colour),
                        floatArrayOf(0f, .5f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                canvas.drawCircle(cx, cy, radius, paint)
            }
            val swell = 1 + .04f * sin(frame.time * 2.4f)
            disc(x, y, unit * .62f * swell * frame.size, hue.mid, .9f * frame.bloom)
            disc(x, y, unit * .26f * swell * frame.size, hue.core, frame.bloom)
            paint.shader = null
            paint.style = Paint.Style.STROKE
            for (age in frame.ages) {
                if (age < 0 || age >= 1.3f) continue
                val life = 1 - age / 1.3f
                paint.strokeWidth = unit * (.03f + .05f * age)
                paint.color = alpha(hue.mid, .7f * life * life)
                canvas.drawCircle(x, y, unit * (.1f + .85f * (1 - life * life * life)), paint)
            }
            paint.style = Paint.Style.FILL
            val edge = unit * .07f
            val rim = alpha(hue.mid, .75f * frame.rim)
            for (side in 0 until 4) {
                val (x0, y0, x1, y1) =
                    when (side) {
                        0 -> listOf(0f, 0f, 0f, edge)
                        1 -> listOf(0f, h, 0f, h - edge)
                        2 -> listOf(0f, 0f, edge, 0f)
                        else -> listOf(w, 0f, w - edge, 0f)
                    }
                paint.color = Color.BLACK
                paint.shader = LinearGradient(x0, y0, x1, y1, rim, hue.mid, Shader.TileMode.CLAMP)
                when (side) {
                    0 -> canvas.drawRect(0f, 0f, w, edge, paint)
                    1 -> canvas.drawRect(0f, h - edge, w, h, paint)
                    2 -> canvas.drawRect(0f, 0f, edge, h, paint)
                    else -> canvas.drawRect(w - edge, 0f, w, h, paint)
                }
            }
            paint.shader = null
            val halfW = unit * .13f + (frame.pillHalfW / 2 - unit * .13f) * g
            val halfH = unit * .13f + (frame.pillHalfH / 2 - unit * .13f) * g
            if (frame.halo > 0)
                disc(x, y, halfW * 1.35f, hue.mid, .55f * frame.halo)
            if (frame.shape > 0) {
                paint.shader = null
                paint.color = alpha(0x1A3FD0, frame.shape)
                canvas.drawRoundRect(x - halfW, y - halfH, x + halfW, y + halfH, halfH, halfH, paint)
            }
        }
    }
}

/** One body of light. Free light, the pulses, the drop that becomes the pill, and the screen rim. */
private const val LIGHT =
    """
uniform float2 uRes;
uniform float uTime;
uniform float uChime;
uniform float3 uCore;
uniform float3 uMid;
uniform float3 uDeep;
uniform float uBloom;
uniform float uGather;
uniform float uShape;
uniform float uHalo;
uniform float uRim;
uniform float uSize;
uniform float4 uPill;
uniform float uAges[6];

float hash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }

float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), u.x),
               mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), u.x), u.y);
}

float flow(float2 p) { return 0.67 * noise(p) + 0.33 * noise(p * 2.1 + 17.0); }

float sq(float x) { return x * x; }

float roundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 p) {
    float unit = min(uRes.x, uRes.y);
    float2 uv = p / unit;
    float2 drift = float2(uTime * 0.31, -uTime * 0.23);
    float2 warp = float2(flow(uv * 2.4 + drift), flow(uv * 2.4 - drift + 5.2)) - 0.5;

    float2 origin = mix(uRes * 0.5, uPill.xy, uGather);
    float dist = length(p + warp * unit * 0.34 - origin);
    float ringDist = length(p + warp * unit * 0.12 - origin);

    float kick = 0.0;
    float wave = 0.0;
    for (int i = 0; i < 6; i++) {
        float age = uAges[i];
        if (age >= 0.0 && age < 1.3) {
            float life = 1.0 - age / 1.3;
            float r = unit * (0.08 + 0.92 * (1.0 - life * life * life)) * uSize;
            float width = unit * (0.030 + 0.075 * age);
            float band = exp(-sq((ringDist - r) / width));
            band += uChime * 0.7 * exp(-sq((ringDist - r * 0.76) / (width * 0.55)));
            wave += band * life * life;
            kick += exp(-age * 8.0) * min(age * 30.0, 1.0);
        }
    }

    float swell = 1.0 + 0.06 * sin(uTime * 2.6) + 0.26 * kick * uSize;
    float radius = unit * mix(0.40, 0.17, uGather) * swell * uSize;
    float soft = exp(-sq(dist / radius));
    float heart = exp(-sq(dist / (radius * 0.40)));
    float light = soft * (0.72 + 0.55 * flow(uv * 4.2 - drift * 2.0));
    light *= uBloom;

    float3 colour = mix(uDeep, uMid, clamp(soft * 1.3, 0.0, 1.0));
    colour = mix(colour, uCore, clamp(heart * 0.9 + 0.5 * kick * soft, 0.0, 1.0));
    float ring = clamp(wave * 0.8, 0.0, 1.0);
    colour = mix(colour, mix(uMid, uCore, 0.55), ring);
    float alpha = clamp(light * 0.96 + ring * (1.0 - light * 0.5), 0.0, 1.0);

    // The one body: a drop of the light that rises and stretches into the pill.
    if (uShape > 0.0 || uHalo > 0.0) {
        float2 size = mix(float2(unit * 0.12), uPill.zw, uGather);
        float2 q = p + warp * unit * 0.24 * (1.0 - uGather) - origin;
        float edge = roundBox(q, size, min(size.x, size.y));
        float inside = 1.0 - smoothstep(-1.5, 1.5, edge);
        float around = exp(-max(edge, 0.0) / (unit * mix(0.11, 0.045, uGather)));
        float shimmer = 0.78 + 0.34 * flow(uv * 6.0 + drift * 4.0);
        float halo = clamp(around * (1.0 - inside) * max(uHalo, uShape * 0.8) * shimmer * (1.0 + kick), 0.0, 1.0);
        colour = mix(colour, uMid, halo);
        alpha = max(alpha, halo);
        float3 night = float3(0.071, 0.090, 0.133);
        float rimIn = 1.0 - smoothstep(0.0, unit * 0.05, -edge);
        float3 body = mix(mix(uCore, uMid, clamp(-edge / (unit * 0.08), 0.0, 1.0)),
                          mix(night, uMid, rimIn * 0.7), smoothstep(0.45, 1.0, uGather));
        colour = mix(colour, body, inside * uShape);
        alpha = max(alpha, inside * uShape);
    }

    // The edges of the screen are alive too.
    float e = min(min(p.x, uRes.x - p.x), min(p.y, uRes.y - p.y));
    float lap = flow(uv * 3.2 + drift * 3.0);
    float rim = clamp(exp(-e / (unit * (0.014 + 0.055 * lap))) * uRim * (0.40 + 0.70 * lap) * (1.0 + 0.9 * kick), 0.0, 1.0);
    colour = mix(colour, uMid, rim * (1.0 - alpha));
    alpha = alpha + rim * (1.0 - alpha);

    // A little grain keeps the soft edges from banding.
    alpha = clamp(alpha + (hash(p) - 0.5) / 160.0 * step(0.004, alpha), 0.0, 1.0);
    return half4(half3(colour * alpha), half(alpha));
}
"""

/** The words and buttons the light settles into. It can be swiped away. */
@SuppressLint("ViewConstructor")
private class PillView(context: Context, private val density: Float) : LinearLayout(context) {
    var swiped: () -> Unit = {}
    var turned: () -> Unit = {}
    private val face = context.resources.getFont(R.font.dm_sans)
    private val body = LinearLayout(context)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var dragging = false

    private fun dp(value: Float) = (value * density).roundToInt()

    init {
        orientation = HORIZONTAL
        body.orientation = LinearLayout.HORIZONTAL
        body.gravity = Gravity.CENTER_VERTICAL
        body.background =
            GradientDrawable().apply {
                setColor(0xFF121722.toInt())
                cornerRadius = dp(30f).toFloat()
                setStroke(dp(1.5f), 0xB36F8FFF.toInt())
            }
        body.setPadding(dp(16f), dp(6f), dp(8f), dp(6f))
        addView(body)
    }

    private fun text(words: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(context).apply {
            text = words
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            typeface = if (bold) Typeface.create(face, Typeface.BOLD) else face
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }

    fun words(title: String, note: String?, hue: Int) {
        body.addView(
            View(context).apply {
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0xFF000000.toInt() or hue)
                    }
            },
            LayoutParams(dp(10f), dp(10f)).apply { marginEnd = dp(10f) },
        )
        body.addView(
            LinearLayout(context).apply {
                orientation = VERTICAL
                addView(text(title, 15f, 0xFFF3F6FF.toInt(), true))
                if (note != null) addView(text(note, 12.5f, 0xFFB9C5D9.toInt()))
            },
            // The words give way first when the screen is narrow or the type is large.
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(14f)
            },
        )
    }

    fun button(words: String, filled: Boolean, click: () -> Unit) {
        val label =
            text(words, 14f, if (filled) 0xFF101A36.toInt() else 0xFF89A6FF.toInt(), true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(14f), 0, dp(14f), 0)
                if (filled)
                    background =
                        android.graphics.drawable.InsetDrawable(
                            GradientDrawable().apply {
                                setColor(0xFF89A6FF.toInt())
                                cornerRadius = dp(18f).toFloat()
                            },
                            0,
                            dp(6f),
                            0,
                            dp(6f),
                        )
                // A background resets padding, so set it again.
                setPadding(dp(14f), 0, dp(14f), 0)
                minHeight = dp(48f)
                minWidth = dp(48f)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    click()
                }
            }
        body.addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, dp(48f)))
    }

    /** Hidden until the light has taken its shape, then it comes up inside it. */
    fun hide() {
        body.alpha = 0f
    }

    fun arrive() {
        body.animate().alpha(1f).setDuration(240).start()
    }

    fun leave(done: () -> Unit) {
        body.animate()
            .alpha(0f)
            .setDuration(260)
            .withEndAction(done)
            .start()
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = event.rawX
            dragging = false
        }
        if (event.actionMasked == MotionEvent.ACTION_MOVE && abs(event.rawX - downX) > slop)
            dragging = true
        return dragging
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val moved = event.rawX - downX
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> downX = event.rawX
            MotionEvent.ACTION_MOVE -> {
                body.translationX = moved
                body.alpha = (1 - abs(moved) / (body.width.coerceAtLeast(1) * .8f)).coerceIn(0f, 1f)
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL ->
                if (abs(moved) > dp(56f)) swiped()
                else body.animate().translationX(0f).alpha(1f).setDuration(180).start()
        }
        return true
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        post { turned() }
    }
}
