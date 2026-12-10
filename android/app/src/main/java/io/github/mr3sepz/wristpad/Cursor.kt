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
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.hypot
import kotlin.math.min

/**
 * Ein eingeblendeter Mauszeiger, gesteuert von der Uhr.
 *
 * Android lässt Apps ohne Root keinen echten Mauszeiger bewegen. Deshalb
 * zeichnet Wristpad einen eigenen Zeiger als Bedienungshilfe-Overlay und
 * löst Klicks als kurzen Touch an der Zeigerspitze aus. Für Apps sieht das
 * aus wie ein Finger-Tipp, nicht wie ein Mausklick (also kein Hover und
 * kein Rechtsklick; dafür gibt es den langen Druck).
 *
 * Ab Android 11 kann der Zeiger auch auf einem externen Bildschirm (DeX)
 * erscheinen und dort klicken.
 */
class Cursor(private val service: AccessibilityService) {

    private companion object {
        const val TAG = "WristpadCursor"
        const val AUTO_HIDE_MS = 2 * 60 * 1000L
    }

    private val main = Handler(Looper.getMainLooper())
    private val hideLater = Runnable { hide() }

    private var view: View? = null
    private var wm: WindowManager? = null
    private var params: WindowManager.LayoutParams? = null
    private var display: Display? = null

    private var x = 0f
    private var y = 0f
    private var w = 1
    private var h = 1

    /** Tempo-Stufe wie bei einer DPI-Taste: 0 = präzise, 1 = normal, 2 = schnell. */
    var speedLevel = 1

    val visible: Boolean get() = view != null
    val onExternalDisplay: Boolean get() = (display?.displayId ?: Display.DEFAULT_DISPLAY) != Display.DEFAULT_DISPLAY

    /** Zeiger einblenden. Gibt false zurück, wenn das System das Overlay ablehnt. */
    fun show(preferExternal: Boolean): Boolean {
        if (view != null) {
            keepAlive()
            return true
        }
        val target = pickDisplay(preferExternal)
        if (!attach(target) && target.displayId != Display.DEFAULT_DISPLAY) {
            // Externer Bildschirm ging nicht: auf dem Handy versuchen.
            val dm = service.getSystemService(DisplayManager::class.java)
            attach(dm.getDisplay(Display.DEFAULT_DISPLAY))
        }
        keepAlive()
        return view != null
    }

    fun hide() {
        main.removeCallbacks(hideLater)
        val v = view ?: return
        runCatching { wm?.removeView(v) }
        view = null
        wm = null
        params = null
        display = null
    }

    /** Bewegung in Uhr-Pixeln; [sens] = Grundfaktor. Schnelle Bewegungen werden verstärkt. */
    fun move(dx: Int, dy: Int, sens: Float) {
        if (view == null) return
        refreshSize()
        val speed = hypot(dx.toFloat(), dy.toFloat())
        // Mehr Fläche auf großen Bildschirmen, dazu etwas Beschleunigung.
        // „Präzise“ fährt langsam und ohne Beschleunigung, damit kleine Ziele treffbar sind.
        val screenScale = (maxOf(w, h) / 1000f).coerceAtLeast(1f)
        val gain = when (speedLevel) {
            0 -> sens * screenScale * 0.3f
            2 -> sens * screenScale * 2f * (1f + min(speed, 30f) / 15f)
            else -> sens * screenScale * (1f + min(speed, 30f) / 15f)
        }
        x = (x + dx * gain).coerceIn(0f, (w - 1).toFloat())
        y = (y + dy * gain).coerceIn(0f, (h - 1).toFloat())
        place()
        keepAlive()
    }

    fun click(long: Boolean): Boolean {
        if (view == null) return false
        keepAlive()
        val path = Path().apply { moveTo(x, y) }
        return dispatch(path, if (long) 700 else 50)
    }

    /** Scrollen per kurzer Wischgeste an der Zeigerposition. */
    fun scroll(up: Boolean): Boolean {
        if (view == null) return false
        keepAlive()
        refreshSize()
        val dist = h * 0.25f
        // Inhalt nach oben scrollen (frühere Stellen zeigen) = Finger nach unten ziehen.
        val y0 = y.coerceIn(dist / 2, h - dist / 2)
        val (from, to) = if (up) (y0 - dist / 2) to (y0 + dist / 2) else (y0 + dist / 2) to (y0 - dist / 2)
        val path = Path().apply { moveTo(x, from); lineTo(x, to) }
        return dispatch(path, 220)
    }

    // ------------------------------------------------------------------

    private fun pickDisplay(preferExternal: Boolean): Display {
        val dm = service.getSystemService(DisplayManager::class.java)
        val default = dm.getDisplay(Display.DEFAULT_DISPLAY)
        // Gesten auf anderen Bildschirmen gibt es erst ab Android 11.
        if (!preferExternal || Build.VERSION.SDK_INT < 30) return default
        return dm.displays.firstOrNull {
            it.displayId != Display.DEFAULT_DISPLAY && it.state == Display.STATE_ON
        } ?: default
    }

    private fun attach(target: Display): Boolean {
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

            val size = (28 * ctx.resources.displayMetrics.density).toInt()
            val lp = WindowManager.LayoutParams(
                size, size,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                if (Build.VERSION.SDK_INT >= 28) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            val v = PointerView(ctx)
            params = lp
            wm = manager
            place(lp)
            manager.addView(v, lp)
            view = v
            true
        } catch (e: Exception) {
            Log.w(TAG, "Overlay auf Bildschirm ${target.displayId} nicht möglich", e)
            view = null
            wm = null
            params = null
            display = null
            false
        }
    }

    private fun place(lp: WindowManager.LayoutParams? = params) {
        lp ?: return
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
