package io.github.mr3sepz.wristpad.backend

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import io.github.mr3sepz.wristpad.IInputService
import java.lang.reflect.Method
import kotlin.system.exitProcess

/**
 * Läuft NICHT in der App, sondern als Shizuku-"UserService" in einem eigenen
 * Prozess mit Shell-Rechten (uid 2000). Nur dort darf man /dev/uhid öffnen
 * und Eingaben in fremde Apps einspeisen.
 *
 * Shizuku verlangt einen Konstruktor ohne Argumente oder mit Context.
 */
class InputService() : IInputService.Stub() {

    @Suppress("unused")
    constructor(context: Context) : this()

    private companion object {
        const val TAG = "WristpadInput"
        const val INJECT_MODE_ASYNC = 0
    }

    private var mouse: UhidDevice? = null
    private var keyboard: UhidDevice? = null
    private var buttons = 0

    override fun destroy() {
        release()
        exitProcess(0)
    }

    override fun status(): String = "uid=${android.os.Process.myUid()}"

    @Synchronized
    override fun mouseMove(dx: Int, dy: Int): Boolean = withMouse { dev ->
        // HID erlaubt pro Report nur -127..127: große Sprünge aufteilen.
        var rx = dx
        var ry = dy
        do {
            val sx = rx.coerceIn(-127, 127)
            val sy = ry.coerceIn(-127, 127)
            dev.send(byteArrayOf(buttons.toByte(), sx.toByte(), sy.toByte(), 0))
            rx -= sx
            ry -= sy
        } while (rx != 0 || ry != 0)
    }

    @Synchronized
    override fun mouseButtons(mask: Int): Boolean = withMouse { dev ->
        buttons = mask and 0x07
        dev.send(byteArrayOf(buttons.toByte(), 0, 0, 0))
    }

    @Synchronized
    override fun mouseWheel(amount: Int): Boolean = withMouse { dev ->
        val a = amount.coerceIn(-127, 127)
        dev.send(byteArrayOf(buttons.toByte(), 0, 0, a.toByte()))
    }

    @Synchronized
    override fun keyTap(hidUsage: Int): Boolean {
        return try {
            val dev = keyboard ?: UhidDevice("Wristpad Keyboard", HidDescriptors.KEYBOARD).also {
                keyboard = it
                // Android braucht nach dem Anlegen einen Moment, bis das Gerät registriert ist.
                Thread.sleep(150)
            }
            dev.send(byteArrayOf(0, 0, hidUsage.toByte(), 0, 0, 0, 0, 0))
            dev.send(ByteArray(8))
            true
        } catch (e: Exception) {
            Log.e(TAG, "keyTap", e)
            false
        }
    }

    override fun androidKey(keyCode: Int): Boolean {
        val inj = injector
        if (inj != null) {
            try {
                val now = SystemClock.uptimeMillis()
                for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                    val ev = KeyEvent(now, now, action, keyCode, 0, 0,
                        KeyEvent.KEYCODE_UNKNOWN, 0, 0, InputDevice.SOURCE_KEYBOARD)
                    inj.second.invoke(inj.first, ev, INJECT_MODE_ASYNC)
                }
                return true
            } catch (e: Exception) {
                Log.w(TAG, "injectInputEvent fehlgeschlagen, nutze 'input keyevent'", e)
            }
        }
        // Rückfall: langsamer (startet einen Prozess), funktioniert aber immer als Shell.
        return try {
            Runtime.getRuntime().exec(arrayOf("input", "keyevent", keyCode.toString())).waitFor() == 0
        } catch (e: Exception) {
            Log.e(TAG, "input keyevent", e)
            false
        }
    }

    @Synchronized
    override fun release() {
        mouse?.close()
        keyboard?.close()
        mouse = null
        keyboard = null
        buttons = 0
    }

    private inline fun withMouse(block: (UhidDevice) -> Unit): Boolean {
        return try {
            val dev = mouse ?: UhidDevice("Wristpad Mouse", HidDescriptors.MOUSE).also {
                mouse = it
                Thread.sleep(150)
            }
            block(dev)
            true
        } catch (e: Exception) {
            Log.e(TAG, "uhid mouse", e)
            false
        }
    }

    /** Verstecktes API: ab Android 14 InputManagerGlobal, davor InputManager. */
    private val injector: Pair<Any, Method>? by lazy {
        val candidates = listOf(
            "android.hardware.input.InputManagerGlobal",
            "android.hardware.input.InputManager",
        )
        for (name in candidates) {
            try {
                val cls = Class.forName(name)
                val instance = cls.getDeclaredMethod("getInstance").invoke(null) ?: continue
                val m = cls.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
                return@lazy instance to m
            } catch (_: Throwable) {
            }
        }
        null
    }
}
