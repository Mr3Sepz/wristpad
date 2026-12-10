package io.github.mr3sepz.wristpad

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.SurfaceControl
import android.view.SurfaceControlViewHost
import android.view.View
import android.view.WindowManager
import kotlin.math.hypot

/**
 * Ein eingeblendeter Mauszeiger, gesteuert von der Uhr.
 *
 * Android lässt Apps ohne Root keinen echten Mauszeiger bewegen. Deshalb
 * zeichnet Wristpad einen eigenen Zeiger als Bedienungshilfe-Overlay und
 * löst Klicks als kurzen Touch an der Zeigerspitze aus.
 *
 * Für externe Bildschirme (DeX) gibt es zwei Wege:
 *  1. ab Android 14: attachAccessibilityOverlayToDisplay – der offizielle Weg
 *     für Bedienungshilfen, auf anderen Bildschirmen zu zeichnen;
 *  2. ab Android 11: ein Overlay-Fenster über einen Display-Context.
 * Klappt beides nicht, erscheint der Zeiger auf dem Handy.
 */
class Cursor(private val service: AccessibilityService, private val prefs: Prefs) : Mouse {

    private companion object {
        const val TAG = "WristpadCursor"
        const val AUTO_HIDE_MS = 2 * 60 * 1000L
    }

    private val main = Handler(Looper.getMainLooper())
    private val hideLater = Runnable { hide() }

    // Weg A: normales Overlay-Fenster
    private var view: View? = null
    private var wm: WindowManager? = null
    private var params: WindowManager.LayoutParams? = null

    // Weg B: Surface, an den Bildschirm gehängt (Android 14+)
    private var host: SurfaceControlViewHost? = null
    private var surface: SurfaceControl? = null

    private var display: Display? = null
    private var method = "–"
    private var lastError = ""

    private var x = 0f
    private var y = 0f
    private var w = 1
    private var h = 1

    override var speedLevel = 1

    override val active: Boolean get() = view != null || surface != null

    private val onExternalDisplay: Boolean
        get() = (display?.displayId ?: Display.DEFAULT_DISPLAY) != Display.DEFAULT_DISPLAY

    override val where: String
        get() = when {
            !active -> "Zeiger aus"
            onExternalDisplay -> "Zeiger auf externem Bildschirm"
            else -> "Zeiger auf dem Handy"
        }

    override val diagnostics: String
        get() {
            val dm = service.getSystemService(DisplayManager::class.java)
            val list = dm.displays.joinToString(", ") {
                "#${it.displayId} ${it.name}" + if (it.state == Display.STATE_ON) "" else " (aus)"
            }
            return buildString {
                append("Bildschirme: ").append(list)
                append("\nZeiger: ").append(if (active) "#${display?.displayId} über $method" else "aus")
                if (lastError.isNotEmpty()) append("\nLetzter Fehler: ").append(lastError)
            }
        }

    override fun show(): Boolean {
        if (active) {
            keepAlive()
            return true
        }
        lastError = ""
        val dm = service.getSystemService(DisplayManager::class.java)
        val target = pickDisplay(dm)
        if (target.displayId != Display.DEFAULT_DISPLAY) {
            if (Build.VERSION.SDK_INT >= 34 && attachSurface(target)) return started()
            if (attachWindow(target)) return started()
        }
        if (attachWindow(dm.getDisplay(Display.DEFAULT_DISPLAY))) return started()
        return false
    }

    private fun started(): Boolean {
        keepAlive()
        return true
    }

    override fun hide() {
        main.removeCallbacks(hideLater)
        view?.let { v -> runCatching { wm?.removeView(v) } }
        view = null
        wm = null
        params = null
        surface?.let { sc ->
            runCatching { SurfaceControl.Transaction().reparent(sc, null).apply() }
        }
        runCatching { host?.release() }
        host = null
        surface = null
        display = null
    }

    override fun move(dx: Int, dy: Int, sens: Float) {
        if (!active) return
        refreshSize()
        val speed = hypot(dx.toFloat(), dy.toFloat())
        // Mehr Fläche auf großen Bildschirmen.
        val screenScale = (maxOf(w, h) / 1000f).coerceAtLeast(1f)
        val gain = sens * screenScale * speedGain(speedLevel, speed)
        x = (x + dx * gain).coerceIn(0f, (w - 1).toFloat())
        y = (y + dy * gain).coerceIn(0f, (h - 1).toFloat())
        place()
        keepAlive()
    }

    override fun click(): Boolean = tap(50)

    override fun secondaryClick(): Boolean = tap(700)

    private fun tap(durationMs: Long): Boolean {
        if (!active) return false
        keepAlive()
        return dispatch(Path().apply { moveTo(x, y) }, durationMs)
    }

    /** Scrollen per kurzer Wischgeste an der Zeigerposition. */
    override fun scroll(up: Boolean): Boolean {
        if (!active) return false
        keepAlive()
        refreshSize()
        val dist = h * 0.25f
        // Inhalt nach oben scrollen (frühere Stellen zeigen) = Finger nach unten ziehen.
        val y0 = y.coerceIn(dist / 2, h - dist / 2)
        val (from, to) = if (up) (y0 - dist / 2) to (y0 + dist / 2) else (y0 + dist / 2) to (y0 - dist / 2)
        return dispatch(Path().apply { moveTo(x, from); lineTo(x, to) }, 220)
    }

    // ------------------------------------------------------------------

    private fun pickDisplay(dm: DisplayManager): Display {
        val default = dm.getDisplay(Display.DEFAULT_DISPLAY)
        // Gesten auf anderen Bildschirmen gibt es erst ab Android 11.
        if (!prefs.preferExternal || Build.VERSION.SDK_INT < 30) return default
        return dm.displays.firstOrNull {
            it.displayId != Display.DEFAULT_DISPLAY && it.state == Display.STATE_ON
        } ?: dm.displays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY } ?: default
    }

    private fun newParams(ctx: Context): WindowManager.LayoutParams {
        val size = (28 * ctx.resources.displayMetrics.density).toInt()
        return WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    /** Weg B (Android 14+): eigene Surface an den Bildschirm hängen. */
    private fun attachSurface(target: Display): Boolean {
        if (Build.VERSION.SDK_INT < 34) return false
        return try {
            val ctx = service.createDisplayContext(target)
            display = target
            refreshSize()
            x = w / 2f
            y = h / 2f
            val size = (28 * ctx.resources.displayMetrics.density).toInt()
            val viewHost = SurfaceControlViewHost(ctx, target, null as IBinder?)
            viewHost.setView(PointerView(ctx), size, size)
            val sc = viewHost.surfacePackage?.surfaceControl ?: throw IllegalStateException("keine Surface")
            service.attachAccessibilityOverlayToDisplay(target.displayId, sc)
            host = viewHost
            surface = sc
            method = "Overlay-Surface (Android 14)"
            place()
            true
        } catch (e: Throwable) {
            Log.w(TAG, "Surface auf #${target.displayId} nicht möglich", e)
            lastError = "Surface #${target.displayId}: ${e.javaClass.simpleName}: ${e.message}"
            runCatching { host?.release() }
            host = null
            surface = null
            display = null
            false
        }
    }

    /** Weg A: Overlay-Fenster über den WindowManager des (Display-)Contexts. */
    private fun attachWindow(target: Display): Boolean {
        return try {
            // Die Bedienungshilfe hängt ihr Fenster-Token an den WindowManager ihres
            // eigenen Contexts; ab Android 11 auch an den eines Display-Contexts.
            val ctx: Context = when {
                target.displayId == Display.DEFAULT_DISPLAY -> service
                Build.VERSION.SDK_INT >= 30 -> service.createDisplayContext(target)
                else -> return false
            }
            val manager = ctx.getSystemService(WindowManager::class.java)
            display = target
            refreshSize()
            x = w / 2f
            y = h / 2f
            val lp = newParams(ctx)
            val v = PointerView(ctx)
            params = lp
            wm = manager
            lp.x = x.toInt()
            lp.y = y.toInt()
            manager.addView(v, lp)
            view = v
            method = if (target.displayId == Display.DEFAULT_DISPLAY) "Overlay-Fenster" else "Overlay-Fenster (Display-Context)"
            true
        } catch (e: Exception) {
            Log.w(TAG, "Fenster auf #${target.displayId} nicht möglich", e)
            if (target.displayId != Display.DEFAULT_DISPLAY || lastError.isEmpty()) {
                lastError = (if (lastError.isEmpty()) "" else "$lastError; ") +
                    "Fenster #${target.displayId}: ${e.javaClass.simpleName}: ${e.message}"
            }
            view = null
            wm = null
            params = null
            display = null
            false
        }
    }

    private fun place() {
        val sc = surface
        if (sc != null) {
            // 1 px versetzt, damit der Klick an (x, y) nicht auf der Zeiger-Surface landet.
            SurfaceControl.Transaction()
                .setPosition(sc, x + 1f, y + 1f)
                .setLayer(sc, Int.MAX_VALUE)
                .setVisibility(sc, true)
                .apply()
            return
        }
        val lp = params ?: return
        lp.x = x.toInt()
        lp.y = y.toInt()
        val v = view ?: return
        runCatching { wm?.updateViewLayout(v, lp) }
    }

    @Suppress("DEPRECATION")
    private fun refreshSize() {
        val d = display ?: return
        val m = DisplayMetrics()
        d.getRealMetrics(m)
        w = m.widthPixels.coerceAtLeast(1)
        h = m.heightPixels.coerceAtLeast(1)
    }

    private fun dispatch(path: Path, durationMs: Long): Boolean {
        val builder = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
        if (Build.VERSION.SDK_INT >= 30) {
            builder.setDisplayId(display?.displayId ?: Display.DEFAULT_DISPLAY)
        }
        return service.dispatchGesture(builder.build(), null, null)
    }

    private fun keepAlive() {
        main.removeCallbacks(hideLater)
        main.postDelayed(hideLater, AUTO_HIDE_MS)
    }

    /** Klassischer Pfeil-Zeiger; die Spitze liegt genau in der linken oberen Ecke. */
    private class PointerView(context: Context) : View(context) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            style = Paint.Style.FILL
        }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF000000.toInt()
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
        }
        private val path = Path()

        override fun onDraw(canvas: Canvas) {
            val s = width.toFloat()
            stroke.strokeWidth = s / 14f
            path.reset()
            path.moveTo(1f, 1f)
            path.lineTo(1f, s * 0.86f)
            path.lineTo(s * 0.26f, s * 0.64f)
            path.lineTo(s * 0.42f, s * 0.97f)
            path.lineTo(s * 0.56f, s * 0.90f)
            path.lineTo(s * 0.40f, s * 0.58f)
            path.lineTo(s * 0.70f, s * 0.58f)
            path.close()
            canvas.drawPath(path, fill)
            canvas.drawPath(path, stroke)
        }
    }
}
