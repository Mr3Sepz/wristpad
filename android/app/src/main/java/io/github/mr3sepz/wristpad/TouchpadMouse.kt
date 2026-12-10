package io.github.mr3sepz.wristpad

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Steuert den ECHTEN Mauszeiger von Samsung DeX.
 *
 * Idee: DeX kann den Handybildschirm als Touchpad nutzen. Wristpad legt per
 * Bedienungshilfe einen „virtuellen Finger“ auf dieses Touchpad und bewegt
 * ihn so, wie man auf der Uhr wischt. DeX übersetzt das in echte
 * Mausbewegungen – mit Hover, Rechtsklick und Scrollen wie mit einer Maus.
 *
 * Voraussetzung: DeX läuft und das Handy zeigt das DeX-Touchpad
 * (in DeX über die Benachrichtigung „Handy als Touchpad verwenden“).
 *
 * Bewegungen werden als fortgesetzter Strich (continueStroke) gesendet,
 * damit der Finger zwischen zwei Nachrichten der Uhr aufliegen bleibt.
 * Erreicht der Finger den Rand, hebt Wristpad ihn an und setzt ihn in der
 * Mitte neu auf – wie man es auf einem echten Touchpad auch tut.
 */
class TouchpadMouse(private val service: AccessibilityService) : Mouse {

    private companion object {
        const val TAG = "WristpadTouchpad"
        const val SEGMENT_MS = 20L
        const val LIFT_AFTER_MS = 250L
        const val MARGIN_X = 0.12f
        const val MARGIN_Y = 0.18f
    }

    private val main = Handler(Looper.getMainLooper())
    private val liftLater = Runnable { lift() }

    private var enabled = false
    private var down = false          // virtueller Finger liegt auf
    private var busy = false          // eine Geste läuft gerade
    private var last: StrokeDescription? = null
    private var fx = 0f
    private var fy = 0f
    private var pendX = 0f
    private var pendY = 0f
    private var recenter = false
    private var afterLift: (() -> Unit)? = null
    private var failures = 0
    private var gestures = 0

    override var speedLevel = 1
    override val active: Boolean get() = enabled
    override val where: String get() = if (enabled) "DeX-Touchpad aktiv" else "Touchpad aus"
    override val diagnostics: String
        get() = "Methode: echter DeX-Zeiger über das DeX-Touchpad\n" +
            "Gesten gesendet: $gestures, abgebrochen: $failures" +
            if (failures > 0 && gestures > 0 && failures * 2 > gestures)
                "\nViele Abbrüche: Ist auf dem Handy das DeX-Touchpad geöffnet?" else ""

    override fun show(): Boolean {
        enabled = true
        return true
    }

    override fun hide() {
        enabled = false
        pendX = 0f
        pendY = 0f
        if (down) lift()
    }

    override fun move(dx: Int, dy: Int, sens: Float) {
        if (!enabled) return
        val speed = hypot(dx.toFloat(), dy.toFloat())
        // DeX beschleunigt selbst; deshalb hier etwas zurückhaltender als beim Overlay.
        val gain = sens * 0.6f * speedGain(speedLevel, speed)
        pendX += dx * gain
        pendY += dy * gain
        pump()
    }

    /** Antippen des Touchpads = Linksklick. */
    override fun click(): Boolean = whenLifted {
        val (w, h) = screen()
        dispatch(listOf(StrokeDescription(point(w / 2, h / 2), 0, 40)), null)
    }

    /** Mit zwei Fingern tippen = Rechtsklick. */
    override fun secondaryClick(): Boolean = whenLifted {
        val (w, h) = screen()
        val off = w * 0.12f
        dispatch(listOf(
            StrokeDescription(point(w / 2 - off, h / 2), 0, 50),
            StrokeDescription(point(w / 2 + off, h / 2), 0, 50),
        ), null)
    }

    /** Mit zwei Fingern ziehen = scrollen. */
    override fun scroll(up: Boolean): Boolean = whenLifted {
        val (w, h) = screen()
        val off = w * 0.12f
        val dist = h * 0.12f
        val y0 = h / 2 - dist / 2
        val y1 = h / 2 + dist / 2
        // Finger nach unten = Inhalt nach oben (wie auf dem Handy).
        val (from, to) = if (up) y0 to y1 else y1 to y0
        dispatch(listOf(
            StrokeDescription(line(w / 2 - off, from, w / 2 - off, to), 0, 120),
            StrokeDescription(line(w / 2 + off, from, w / 2 + off, to), 0, 120),
        ), null)
    }

    // ------------------------------------------------------------------

    /** Führt [action] aus, sobald der virtuelle Finger abgehoben ist. */
    private fun whenLifted(action: () -> Unit): Boolean {
        if (!enabled) return false
        if (down || busy) {
            afterLift = action
            main.removeCallbacks(liftLater)
            if (!busy) lift()
        } else {
            action()
        }
        return true
    }

    private fun pump() {
        if (busy || !enabled) return
        if (abs(pendX) < 0.5f && abs(pendY) < 0.5f) {
            if (down) {
                main.removeCallbacks(liftLater)
                main.postDelayed(liftLater, LIFT_AFTER_MS)
            }
            return
        }
        main.removeCallbacks(liftLater)
        val (w, h) = screen()
        if (!down) {
            fx = w / 2
            fy = h / 2
        }
        val tx = (fx + pendX).coerceIn(w * MARGIN_X, w * (1 - MARGIN_X))
        val ty = (fy + pendY).coerceIn(h * MARGIN_Y, h * (1 - MARGIN_Y))
        pendX -= tx - fx
        pendY -= ty - fy
        // Am Rand angekommen: nach diesem Stück anheben und in der Mitte neu aufsetzen.
        recenter = abs(pendX) >= 0.5f || abs(pendY) >= 0.5f
        if (tx == fx && ty == fy) {
            lift()
            return
        }

        val path = line(fx, fy, tx, ty)
        val stroke = last?.takeIf { down }?.continueStroke(path, 0, SEGMENT_MS, true)
            ?: StrokeDescription(path, 0, SEGMENT_MS, true)
        dispatch(listOf(stroke)) { ok ->
            if (ok) {
                last = stroke
                down = true
                fx = tx
                fy = ty
                if (recenter) lift() else pump()
            } else {
                resetFinger()
                pump()
            }
        }
    }

    /** Virtuellen Finger anheben (Strich ohne Fortsetzung beenden). */
    private fun lift() {
        main.removeCallbacks(liftLater)
        if (busy) return
        val prev = last
        if (!down || prev == null) {
            resetFinger()
            runAfterLift()
            return
        }
        val end = prev.continueStroke(point(fx, fy), 0, 10, false)
        dispatch(listOf(end)) {
            resetFinger()
            runAfterLift()
            pump()
        }
    }

    private fun runAfterLift() {
        val a = afterLift ?: return
        afterLift = null
        a()
    }

    private fun resetFinger() {
        down = false
        last = null
    }

    private fun dispatch(strokes: List<StrokeDescription>, done: ((Boolean) -> Unit)?) {
        val b = GestureDescription.Builder()
        strokes.forEach { b.addStroke(it) }
        if (Build.VERSION.SDK_INT >= 30) b.setDisplayId(Display.DEFAULT_DISPLAY)
        busy = true
        gestures++
        val ok = try {
            service.dispatchGesture(b.build(), object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) {
                    busy = false
                    done?.invoke(true)
                }

                override fun onCancelled(g: GestureDescription?) {
                    busy = false
                    failures++
                    done?.invoke(false)
                }
            }, main)
        } catch (e: Exception) {
            Log.w(TAG, "dispatchGesture", e)
            false
        }
        if (!ok) {
            busy = false
            failures++
            done?.invoke(false)
        }
    }

    private fun point(x: Float, y: Float) = Path().apply { moveTo(x, y) }

    private fun line(x0: Float, y0: Float, x1: Float, y1: Float) = Path().apply {
        moveTo(x0, y0)
        lineTo(x1, y1)
    }

    @Suppress("DEPRECATION")
    private fun screen(): Pair<Float, Float> {
        val wm = service.getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= 30) {
            val r = wm.currentWindowMetrics.bounds
            r.width().toFloat() to r.height().toFloat()
        } else {
            val dm = android.util.DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels.toFloat() to dm.heightPixels.toFloat()
        }
    }
}
