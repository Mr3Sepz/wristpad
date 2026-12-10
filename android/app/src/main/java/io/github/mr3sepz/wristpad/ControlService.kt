package io.github.mr3sepz.wristpad

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * Die einzige Komponente, die Wristpad zum Arbeiten braucht.
 *
 * Als Bedienungshilfe läuft sie dauerhaft im Hintergrund (ohne eigene
 * Benachrichtigung), empfängt die Befehle der Uhr und darf
 *  - an eine Bildschirmstelle tippen oder wischen (ab Android 8),
 *  - Steuerkreuz-/Pfeiltasten senden (ab Android 13).
 */
class ControlService : AccessibilityService() {

    companion object {
        private const val TAG = "Wristpad"

        @Volatile
        var instance: ControlService? = null
            private set

        @Volatile
        var lastWatchContact = 0L
            private set

        @Volatile
        var lastAction = "–"
            private set
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private var link: PebbleLink? = null
    private var cursor: Cursor? = null

    override fun onServiceConnected() {
        prefs = Prefs(this)
        link = PebbleLink(this, Protocol.WATCH_UUID, main, ::onWatchMessage).also { it.start() }
        cursor = Cursor(this)
        instance = this
        link?.sendStatus("Bereit")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        cursor?.hide()
        cursor = null
        link?.stop()
        link = null
        instance = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    /** Testknopf in der App: wirkt wie ein Druck auf der Uhr, nur verzögert. */
    fun simulate(cmd: Int, arg: Int, delayMs: Long) {
        main.postDelayed({
            onWatchMessage(mapOf(Protocol.KEY_CMD to cmd.toLong(), Protocol.KEY_ARG to arg.toLong()))
        }, delayMs)
    }

    private fun onWatchMessage(msg: Map<Int, Any>) {
        lastWatchContact = System.currentTimeMillis()
        val cmd = (msg[Protocol.KEY_CMD] as? Long)?.toInt() ?: return
        val arg = (msg[Protocol.KEY_ARG] as? Long)?.toInt() ?: 0

        // Mausbewegungen kommen sehr oft: schnell abarbeiten, ohne Status-Text.
        if (cmd == Protocol.CMD_MOVE) {
            val dx = (msg[Protocol.KEY_DX] as? Long)?.toInt() ?: 0
            val dy = (msg[Protocol.KEY_DY] as? Long)?.toInt() ?: 0
            val c = cursor ?: return
            if (!c.visible && !showCursor()) return
            c.move(dx, dy, prefs.mouseSensX10 / 10f)
            return
        }

        val (name, ok) = try {
            when (cmd) {
                Protocol.CMD_HELLO -> {
                    link?.sendStatus("Verbunden: " + prefs.method.label.substringBefore(" ("))
                    "Uhr verbunden" to true
                }
                Protocol.CMD_NEXT -> "Weiter" to page(next = true)
                Protocol.CMD_PREV -> "Zurück" to page(next = false)
                Protocol.CMD_KEY -> keyName(arg) to key(arg)
                Protocol.CMD_MOUSE_ON -> "Zeiger an" to showCursor()
                Protocol.CMD_MOUSE_OFF -> {
                    cursor?.hide()
                    "Zeiger aus" to true
                }
                Protocol.CMD_SPEED -> {
                    val level = arg.coerceIn(0, 2)
                    cursor?.speedLevel = level
                    val name = "Tempo: " + Protocol.SPEED_NAMES[level]
                    val where = when {
                        cursor?.visible != true -> ""
                        cursor?.onExternalDisplay == true -> " · externer Bildschirm"
                        else -> " · Handy"
                    }
                    link?.sendStatus(name + where)
                    name to true
                }
                Protocol.CMD_CLICK -> "Klick" to (showCursor() && cursor!!.click(long = false))
                Protocol.CMD_LONGCLICK -> "Langer Druck" to (showCursor() && cursor!!.click(long = true))
                Protocol.CMD_SCROLL -> (if (arg == 0) "Scrollen hoch" else "Scrollen runter") to
                    (showCursor() && cursor!!.scroll(up = arg == 0))
                else -> "Unbekannt ($cmd)" to false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Befehl $cmd", e)
            "Befehl $cmd" to false
        }

        lastAction = if (ok) name else "$name – fehlgeschlagen"
        if (!ok) link?.sendStatus("$name ging nicht")
    }

    /** Zeiger einblenden (falls nötig) und der Uhr sagen, wo er ist. */
    fun showCursor(): Boolean {
        val c = cursor ?: return false
        if (c.visible) return true
        val ok = c.show(prefs.preferExternal)
        link?.sendStatus(
            when {
                !ok -> "Zeiger nicht möglich"
                c.onExternalDisplay -> "Zeiger auf externem Bildschirm"
                else -> "Zeiger auf dem Handy"
            }
        )
        return ok
    }

    fun hideCursor() {
        cursor?.hide()
    }

    private fun page(next: Boolean): Boolean {
        val forward = next != prefs.invert
        return when (prefs.method) {
            PageMethod.TAP -> {
                val edge = prefs.tapEdgePercent / 100f
                tapAt(if (forward) 1f - edge else edge)
            }
            PageMethod.SWIPE -> swipe(forward)
            PageMethod.ARROWS -> key(if (forward) Protocol.KEY_RIGHT else Protocol.KEY_LEFT)
        }
    }

    private fun key(which: Int): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        val action = when (which) {
            Protocol.KEY_UP -> GLOBAL_ACTION_DPAD_UP
            Protocol.KEY_DOWN -> GLOBAL_ACTION_DPAD_DOWN
            Protocol.KEY_LEFT -> GLOBAL_ACTION_DPAD_LEFT
            Protocol.KEY_RIGHT -> GLOBAL_ACTION_DPAD_RIGHT
            Protocol.KEY_OK -> GLOBAL_ACTION_DPAD_CENTER
            else -> return false
        }
        return performGlobalAction(action)
    }

    private fun keyName(which: Int) = when (which) {
        Protocol.KEY_UP -> "Pfeil hoch"
        Protocol.KEY_DOWN -> "Pfeil runter"
        Protocol.KEY_LEFT -> "Pfeil links"
        Protocol.KEY_RIGHT -> "Pfeil rechts"
        Protocol.KEY_OK -> "OK"
        else -> "Taste $which"
    }

    /** Kurzer Tipp bei [xFraction] der Breite, auf halber Höhe. */
    private fun tapAt(xFraction: Float): Boolean {
        val (w, h) = screenSize()
        val path = Path().apply { moveTo(w * xFraction, h * 0.5f) }
        return gesture(path, 40)
    }

    /** Wischen wie mit dem Finger: nach links = weiter. */
    private fun swipe(forward: Boolean): Boolean {
        val (w, h) = screenSize()
        val y = h * 0.5f
        val path = Path().apply {
            if (forward) {
                moveTo(w * 0.8f, y); lineTo(w * 0.2f, y)
            } else {
                moveTo(w * 0.2f, y); lineTo(w * 0.8f, y)
            }
        }
        return gesture(path, 180)
    }

    private fun gesture(path: Path, durationMs: Long): Boolean {
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        return dispatchGesture(g, null, null)
    }

    @Suppress("DEPRECATION")
    private fun screenSize(): Pair<Float, Float> {
        val wm = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            b.width().toFloat() to b.height().toFloat()
        } else {
            val dm = android.util.DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels.toFloat() to dm.heightPixels.toFloat()
        }
    }
}
