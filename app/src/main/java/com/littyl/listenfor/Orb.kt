package com.littyl.listenfor

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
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
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** The owner's choice to have the glow. It also needs "Display over other apps". */
internal const val ORB = "orb"

/** When each impact of a visit landed, in ms after the first one. */
internal fun interface Rhythm {
    fun of(event: SoundEvent): LongArray
}

/**
 * Stands in until the knock reader reports each impact: one ripple for a knock tagged as single,
 * three even ones otherwise (more if the event counts more), and the two notes of a bell.
 */
internal val GuessedRhythm = Rhythm { event ->
    if (event.name == "Doorbell") longArrayOf(0, 430)
    else {
        val knocks = if (event.count == 1) 1 else event.count.coerceIn(3, 8)
        LongArray(knocks) { it * 270L }
    }
}

/** The one line to change when W1's visit read-out lands. */
private val rhythm: Rhythm = GuessedRhythm

/** Cobalt for knocks, a clear aqua for the bell. */
private class Hue(val core: Int, val mid: Int, val deep: Int)

private val Cobalt = Hue(0xD3DFFF, 0x6F8FFF, 0x204BEB)
private val Aqua = Hue(0xD2FAFF, 0x46D3E6, 0x0A7FB8)

private fun Int.a(alpha: Float) = ((alpha * 255).roundToInt() shl 24) or this

private const val SIZE_DP = 240
private const val HEADS_UP_MS = 1_600L
/** The glow arrives first, and the notification's own buzz finishes, before the knocks replay. */
private const val LEAD_MS = 700L
private const val RIPPLE_MS = 1_200L
private const val REPLAY_GAP_MS = 2_200L
private const val PILL_AT_MS = 850L
private const val STAY_MS = 12_000L

/**
 * The glow over other apps: a light from the top corner with one ring for each knock heard, and a
 * small pill to answer with. It exists only while there is something to show.
 *
 * The glow window never takes touches and stays at or below the opacity Android lets touches pass
 * through. Only the pill, a window of its own, can be touched.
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
    private var glow: GlowWindow? = null
    private var pill: PillView? = null
    private var shown: String? = null
    private var previewing = false
    private val running = mutableListOf<Animator>()

    private fun dp(value: Float) = (value * density).roundToInt()

    /** Follow the active alert. Updates to the one already shown change nothing. */
    fun on(event: SoundEvent?) {
        if (event == null) {
            shown = null
            fade()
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

    /** Settings' "Show me": the glow and a pill, over our own screen. Nothing is paused or saved. */
    fun preview() {
        if (!Access.overlay(app)) return
        val event = SoundEvent("Knock", 3, id = "orb-preview-" + System.nanoTime())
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
        stopTimeline()
        removePill()
        val bell = event.name == "Doorbell"
        val hue = if (bell) Aqua else Cobalt
        val window = glow ?: addGlow() ?: return
        window.dress(hue, bell)
        val offsets = rhythm.of(event)
        val still = still()
        Log.i(
            "ListenForOrb",
            "show ${event.name} ${if (event.headsUp) "heads-up" else "alert"} " +
                "impacts=${offsets.joinToString(",")} still=$still",
        )
        if (event.headsUp) return breatheOnce(window, still)
        if (still) {
            window.rest(1f)
            window.still(offsets.size)
        } else {
            rise(window.halo, 1f, 480)
            rise(window.core, 1f, 360)
            for (round in 0..1) {
                val start = LEAD_MS + round * (offsets.last() + REPLAY_GAP_MS)
                offsets.forEach { at -> main.postDelayed({ ripple(window, bell) }, start + at) }
                if (bell) main.postDelayed({ shimmer(window) }, start)
            }
            main.postDelayed(
                { breathe(window) },
                LEAD_MS + 2 * (offsets.last() + REPLAY_GAP_MS),
            )
        }
        // One buzz per ripple of the first replay.
        main.postDelayed({ Haptics.rhythm(app, offsets) }, LEAD_MS)
        main.postDelayed({ addPill(event, hue) }, if (still) 0 else PILL_AT_MS)
        main.postDelayed({ fade() }, STAY_MS)
    }

    /** A maybe: one faint breath, and gone. */
    private fun breatheOnce(window: GlowWindow, still: Boolean) {
        if (still) window.rest(.6f)
        else {
            listOf(window.halo, window.core).forEach { view ->
                animate(HEADS_UP_MS - 100, LinearInterpolator()) { t ->
                    val up = if (t < .4f) t / .4f else 1 - (t - .4f) / .6f
                    val eased = up * up * (3 - 2 * up)
                    view.alpha = .9f * eased
                    view.scaleX = .76f + .24f * eased
                    view.scaleY = view.scaleX
                }
            }
        }
        main.postDelayed({ clear() }, HEADS_UP_MS)
    }

    private fun rise(view: View, to: Float, ms: Long) {
        val from = view.alpha
        val size = view.scaleX
        animate(ms, DecelerateInterpolator(1.6f)) { t ->
            view.alpha = from + (to - from) * t
            view.scaleX = size + (1 - size) * t
            view.scaleY = view.scaleX
        }
    }

    private fun ripple(window: GlowWindow, bell: Boolean) {
        val ring = window.ring()
        animate(
            if (bell) RIPPLE_MS + 300 else RIPPLE_MS,
            PathInterpolator(.12f, .55f, .3f, 1f),
            { window.removeView(ring) },
        ) { t ->
            ring.scaleX = .1f + .9f * t
            ring.scaleY = ring.scaleX
            ring.alpha = if (t < .45f) 1f else (1 - t) / .55f
        }
        // The orb answers each knock.
        animate(260, LinearInterpolator()) { t ->
            val hit = if (t < .25f) t / .25f else 1 - (t - .25f) / .75f
            window.core.scaleX = 1 + .38f * hit
            window.core.scaleY = window.core.scaleX
            window.flash.alpha = hit
        }
    }

    /** The decay of a chime: a light that trembles and settles. */
    private fun shimmer(window: GlowWindow) {
        animate(1_500, LinearInterpolator()) { t ->
            window.halo.alpha = 1 - .34f * (1 - t) * abs(kotlin.math.sin(t * 5 * Math.PI)).toFloat()
        }
    }

    private fun breathe(window: GlowWindow) {
        val breath = ValueAnimator.ofFloat(1f, .62f)
        breath.duration = 1_300
        breath.repeatCount = ValueAnimator.INFINITE
        breath.repeatMode = ValueAnimator.REVERSE
        breath.addUpdateListener {
            window.halo.alpha = it.animatedValue as Float
            window.halo.scaleX = .9f + .1f * (it.animatedValue as Float)
            window.halo.scaleY = window.halo.scaleX
        }
        running += breath
        breath.start()
    }

    private fun animate(
        ms: Long,
        curve: android.animation.TimeInterpolator,
        done: () -> Unit = {},
        frame: (Float) -> Unit,
    ) {
        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.duration = ms
        animator.interpolator = curve
        animator.addUpdateListener { frame(it.animatedValue as Float) }
        animator.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    running -= animation
                    done()
                }
            }
        )
        running += animator
        animator.start()
    }

    private fun stopTimeline() {
        main.removeCallbacksAndMessages(null)
        running.toList().forEach {
            it.removeAllListeners()
            it.cancel()
        }
        running.clear()
        glow?.settle()
    }

    private fun fade() {
        val window = glow ?: return
        Log.i("ListenForOrb", "fade, alert ${if (shown == null) "over" else "still active"}")
        main.removeCallbacksAndMessages(null)
        running.toList().forEach {
            it.removeAllListeners()
            it.cancel()
        }
        running.clear()
        // The one leaving now, not one that has taken its place by the time it is gone.
        pill?.let { old -> old.leave { if (pill === old) removePill() } }
        if (still()) return clear()
        val halo = window.halo.alpha
        val core = window.core.alpha
        animate(650, LinearInterpolator(), { clear() }) { t ->
            window.halo.alpha = halo * (1 - t)
            window.core.alpha = core * (1 - t)
            window.flash.alpha = 0f
        }
    }

    /** Take both windows away. Safe to call twice, and after Android has taken the permission. */
    fun clear() {
        main.removeCallbacksAndMessages(null)
        running.toList().forEach {
            it.removeAllListeners()
            it.cancel()
        }
        running.clear()
        removePill()
        glow?.let { remove(it) }
        glow = null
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
                gravity = Gravity.TOP or Gravity.RIGHT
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

    private fun addGlow(): GlowWindow? {
        val side = dp(SIZE_DP.toFloat())
        val window = GlowWindow(context, side, density)
        return if (add(window, params(side, side, false))) window.also { glow = it } else null
    }

    /** How far the corner is taken up by bars or a cutout, as (right, top). */
    private fun safe(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT < 30) return 0 to dp(24f)
        val insets =
            windows.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
        return insets.right to insets.top
    }

    private fun screenWidth() =
        if (Build.VERSION.SDK_INT >= 30) windows.currentWindowMetrics.bounds.width()
        else context.resources.displayMetrics.widthPixels

    private fun place(params: WindowManager.LayoutParams) {
        val (right, top) = safe()
        // Leave the orb showing beside it, unless a narrow screen needs the room.
        params.x = maxOf(right, minOf(right + dp(44f), screenWidth() - params.width - dp(8f)))
        // Below Android's own heads-up banner, which drops over the top of the screen. Held
        // upright it opens with its buttons showing, so it is taller.
        val upright =
            context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        params.y = top + dp(if (upright) 156f else 82f)
    }

    private fun addPill(event: SoundEvent, hue: Hue) {
        if (event.id != shown) return
        val presenter = app.presenter
        val view = PillView(context, density)
        val title = event.headline
        val note =
            when {
                !presenter.interrupted -> null
                app.preferences.getString("playback", "Pause + chime") ==
                    "Lower volume + chime" && !presenter.strongAlert -> "Lowered your volume"
                else -> "Paused your film"
            }
        view.words(title, if (previewing) "Preview" else note, hue.mid)
        if (previewing) view.button("Close", true) { fade() }
        else if (presenter.interrupted) view.button("Resume", true) { presenter.dismiss() }
        else if (presenter.playing)
            view.button("Pause", true) {
                // A real pause key, so the film stays paused until the owner presses play.
                val audio = app.getSystemService(AudioManager::class.java)
                listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach {
                    audio.dispatchMediaKeyEvent(KeyEvent(it, KeyEvent.KEYCODE_MEDIA_PAUSE))
                }
                fade()
            }
        if (!previewing)
            view.button(rejectLabel(event.name, false), false) {
                app.scope.launch { app.feedback(event.id, "No") }
                presenter.dismiss()
            }
        view.swiped = { fade() }
        view.turned = {
            val params = view.layoutParams as WindowManager.LayoutParams
            place(params)
            if (view.isAttachedToWindow) windows.updateViewLayout(view, params)
        }
        // Sized here: a wrap-content window is first measured at dialog width, which cuts buttons.
        view.measure(
            View.MeasureSpec.makeMeasureSpec(screenWidth() - dp(16f), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val params = params(view.measuredWidth, view.measuredHeight, true).also(::place)
        if (!add(view, params)) return
        pill = view
        if (!still()) view.arrive()
    }

    private fun removePill() {
        pill?.let { remove(it) }
        pill = null
    }
}

/**
 * Halo, orb, ripples. Each is its own view drawing one cached gradient, so a frame only changes a
 * scale or an alpha and the gradient is never rebuilt.
 */
@SuppressLint("ViewConstructor")
private class GlowWindow(context: Context, private val side: Int, private val density: Float) :
    FrameLayout(context) {
    private var hue = Cobalt
    private var double = false
    private val layers: MutableList<Layer> = mutableListOf()
    val halo = layer { canvas, paint -> drawHalo(canvas, paint) }
    val core = layer { canvas, paint -> drawCore(canvas, paint, 56f, 1f) }
    val flash = layer { canvas, paint -> drawCore(canvas, paint, 96f, .85f) }

    init {
        settle()
        halo.alpha = 0f
        core.alpha = 0f
        halo.scaleX = .6f
        halo.scaleY = .6f
        core.scaleX = .6f
        core.scaleY = .6f
    }

    fun dress(hue: Hue, double: Boolean) {
        this.hue = hue
        this.double = double
        layers.forEach {
            it.build()
            it.invalidate()
        }
    }

    /** Back to rest: no rings, no flash. */
    fun settle() {
        for (i in childCount - 1 downTo 0) {
            val child = getChildAt(i)
            if (child !== halo && child !== core && child !== flash) removeViewAt(i)
        }
        flash.alpha = 0f
    }

    /** Full size at a fixed strength, for reduced motion. */
    fun rest(alpha: Float) {
        listOf(halo, core).forEach {
            it.alpha = alpha
            it.scaleX = 1f
            it.scaleY = 1f
        }
    }

    fun ring(): View {
        val ring = Layer { canvas, paint -> drawRing(canvas, paint, 1f) }
        ring.alpha = 0f
        ring.scaleX = .1f
        ring.scaleY = .1f
        addView(ring, LayoutParams(side, side))
        return ring
    }

    /** Reduced motion: one fixed arc for each knock. */
    fun still(count: Int) {
        for (i in 0 until count.coerceAtMost(6)) {
            val ring = ring()
            ring.alpha = 1f
            ring.scaleX = .34f + .13f * i
            ring.scaleY = ring.scaleX
        }
    }

    private fun layer(draw: Layer.(Canvas, Paint) -> Unit): View {
        val layer = Layer(draw)
        layers += layer
        addView(layer, LayoutParams(side, side))
        return layer
    }

    private inner class Layer(private val draw: Layer.(Canvas, Paint) -> Unit) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

        init {
            pivotX = side.toFloat()
            pivotY = 0f
        }

        fun build() {
            paint.shader = null
        }

        override fun onDraw(canvas: Canvas) = draw(canvas, paint)

        // Alpha then multiplies into the draw instead of needing an offscreen buffer.
        override fun hasOverlappingRendering() = false
    }

    private fun drawHalo(canvas: Canvas, paint: Paint) {
        val corner = side.toFloat()
        paint.shader =
            RadialGradient(
                corner,
                0f,
                side * .97f,
                intArrayOf(
                    hue.mid.a(.96f),
                    hue.mid.a(.78f),
                    hue.deep.a(.60f),
                    hue.deep.a(.30f),
                    hue.deep.a(.09f),
                    hue.deep.a(0f),
                ),
                floatArrayOf(0f, .16f, .36f, .58f, .80f, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawCircle(corner, 0f, side * .97f, paint)
        // Light under a door: a seam of it along each edge of the corner.
        val reach = side * .92f
        for ((thickness, strength) in listOf(2f * density to 1f, 8f * density to .28f)) {
            paint.shader =
                LinearGradient(
                    corner - reach,
                    0f,
                    corner,
                    0f,
                    intArrayOf(hue.mid.a(0f), hue.mid.a(.75f * strength), hue.core.a(strength)),
                    floatArrayOf(0f, .6f, 1f),
                    Shader.TileMode.CLAMP,
                )
            canvas.drawRect(corner - reach, 0f, corner, thickness, paint)
            paint.shader =
                LinearGradient(
                    corner,
                    reach,
                    corner,
                    0f,
                    intArrayOf(hue.mid.a(0f), hue.mid.a(.75f * strength), hue.core.a(strength)),
                    floatArrayOf(0f, .6f, 1f),
                    Shader.TileMode.CLAMP,
                )
            canvas.drawRect(corner - thickness, 0f, corner, reach, paint)
        }
    }

    private fun drawCore(canvas: Canvas, paint: Paint, radiusDp: Float, strength: Float) {
        val x = side - 5 * density
        val y = 5 * density
        val radius = radiusDp * density
        paint.shader =
            RadialGradient(
                x,
                y,
                radius,
                intArrayOf(
                    hue.core.a(strength),
                    hue.core.a(.94f * strength),
                    hue.mid.a(.62f * strength),
                    hue.mid.a(.18f * strength),
                    hue.mid.a(0f),
                ),
                floatArrayOf(0f, .22f, .46f, .72f, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawCircle(x, y, radius, paint)
    }

    private fun drawRing(canvas: Canvas, paint: Paint, strength: Float) {
        val corner = side.toFloat()
        // A soft swell with a bright crest; a bell has a second, finer one inside it.
        val colors =
            if (double)
                intArrayOf(
                    hue.mid.a(0f),
                    hue.mid.a(0f),
                    hue.core.a(.62f * strength),
                    hue.mid.a(.06f * strength),
                    hue.mid.a(.40f * strength),
                    hue.core.a(.86f * strength),
                    hue.mid.a(.28f * strength),
                    hue.mid.a(0f),
                )
            else
                intArrayOf(
                    hue.mid.a(0f),
                    hue.mid.a(.07f * strength),
                    hue.mid.a(.26f * strength),
                    hue.mid.a(.62f * strength),
                    hue.core.a(.84f * strength),
                    hue.mid.a(.34f * strength),
                    hue.mid.a(0f),
                )
        val stops =
            if (double) floatArrayOf(0f, .66f, .72f, .77f, .87f, .925f, .96f, 1f)
            else floatArrayOf(0f, .56f, .74f, .86f, .915f, .955f, 1f)
        paint.shader =
            RadialGradient(corner, 0f, side * .98f, colors, stops, Shader.TileMode.CLAMP)
        canvas.drawCircle(corner, 0f, side * .98f, paint)
    }
}

/** The answer pill. It slides out from beside the orb and can be swiped away. */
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
                setColor(0xF5121722.toInt())
                cornerRadius = dp(30f).toFloat()
                setStroke(dp(1f), 0x6689A6FF)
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

    fun arrive() {
        body.alpha = 0f
        body.translationX = dp(72f).toFloat()
        body.animate()
            .alpha(1f)
            .translationX(0f)
            .setDuration(420)
            .setInterpolator(PathInterpolator(.2f, .9f, .25f, 1.04f))
            .start()
    }

    fun leave(done: () -> Unit) {
        body.animate()
            .alpha(0f)
            .translationX(dp(72f).toFloat())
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
