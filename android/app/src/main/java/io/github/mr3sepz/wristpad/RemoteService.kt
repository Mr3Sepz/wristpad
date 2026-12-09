package io.github.mr3sepz.wristpad

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import android.view.KeyEvent
import io.github.mr3sepz.wristpad.backend.ShizukuBackend
import io.github.mr3sepz.wristpad.backend.TapService
import kotlin.math.hypot
import kotlin.math.min

/**
 * Vordergrunddienst: empfängt Befehle der Uhr und führt sie aus.
 * Alle Eingaben laufen auf einem eigenen Thread, damit die UI nie blockiert.
 */
class RemoteService : Service() {

    companion object {
        private const val TAG = "RemoteService"
        private const val CHANNEL = "remote"
        private const val NOTIF_ID = 1

        @Volatile var running = false
            private set
        @Volatile var lastWatchContact = 0L
            private set
        @Volatile var lastAction = "–"
            private set
        @Volatile var instance: RemoteService? = null
            private set

        fun start(ctx: Context) {
            val i = Intent(ctx, RemoteService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, RemoteService::class.java))
        }
    }

    private lateinit var thread: HandlerThread
    private lateinit var worker: Handler
    private lateinit var link: PebbleLink
    private lateinit var prefs: Prefs

    // Nachkommareste der Mausbewegung, damit langsame Bewegungen nicht verloren gehen.
    private var remX = 0f
    private var remY = 0f

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        startInForeground()
        thread = HandlerThread("wristpad-input").also { it.start() }
        worker = Handler(thread.looper)
        link = PebbleLink(this, Protocol.WATCH_UUID, worker, ::onWatchMessage)
        link.start()
        ShizukuBackend.init()
        ShizukuBackend.bindIfAllowed()
        running = true
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        running = false
        instance = null
        link.stop()
        ShizukuBackend.service?.let { s -> runCatching { s.release() } }
        ShizukuBackend.shutdown()
        thread.quitSafely()
        super.onDestroy()
    }

    /** Testknopf in der App: wie ein Druck auf der Uhr, aber verzögert. */
    fun simulate(cmd: Int, delayMs: Long) {
        worker.postDelayed({ onWatchMessage(mapOf(Protocol.KEY_CMD to cmd.toLong())) }, delayMs)
    }

    fun releaseDevices() {
        worker.post { ShizukuBackend.service?.let { runCatching { it.release() } } }
    }

    private fun onWatchMessage(msg: Map<Int, Any>) {
        lastWatchContact = System.currentTimeMillis()
        val cmd = (msg[Protocol.KEY_CMD] as? Long)?.toInt() ?: return
        val dx = (msg[Protocol.KEY_DX] as? Long)?.toInt() ?: 0
        val dy = (msg[Protocol.KEY_DY] as? Long)?.toInt() ?: 0

        val ok = try {
            when (cmd) {
                Protocol.CMD_HELLO -> {
                    link.sendStatus(statusLine()); true
                }
                Protocol.CMD_NEXT -> page(next = true)
                Protocol.CMD_PREV -> page(next = false)
                Protocol.CMD_MOVE -> move(dx, dy)
                Protocol.CMD_CLICK -> click(Hid.BTN_LEFT)
                Protocol.CMD_RCLICK -> click(Hid.BTN_RIGHT)
                Protocol.CMD_SCROLL -> {
                    val amount = if (prefs.invertScroll) -dy else dy
                    shizuku()?.mouseWheel(amount) ?: false
                }
                else -> true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Befehl $cmd", e)
            false
        }

        if (cmd != Protocol.CMD_MOVE) lastAction = "Befehl $cmd: " + if (ok) "ok" else "FEHLER"
        if (!ok) link.sendStatus("Fehler: " + statusLine())
    }

    private fun page(next: Boolean): Boolean {
        val forward = next != prefs.invert
        return when (prefs.method) {
            PageMethod.TAP -> {
                val tap = TapService.instance ?: return false
                val edge = prefs.tapEdgePercent / 100f
                tap.tapAt(if (forward) 1f - edge else edge)
            }
            PageMethod.ARROWS -> shizuku()?.keyTap(if (forward) Hid.RIGHT else Hid.LEFT) ?: false
            PageMethod.PAGE_KEYS -> shizuku()?.keyTap(if (forward) Hid.PAGE_DOWN else Hid.PAGE_UP) ?: false
            PageMethod.VOLUME -> shizuku()?.androidKey(
                if (forward) KeyEvent.KEYCODE_VOLUME_DOWN else KeyEvent.KEYCODE_VOLUME_UP
            ) ?: false
        }
    }

    private fun move(dx: Int, dy: Int): Boolean {
        val s = shizuku() ?: return false
        val sens = prefs.sensitivityX10 / 10f
        val accel = prefs.accelX10 / 10f
        val speed = hypot(dx.toFloat(), dy.toFloat())
        val gain = sens * (1f + accel * min(speed, 30f) / 10f)
        val fx = dx * gain + remX
        val fy = dy * gain + remY
        val ix = fx.toInt()
        val iy = fy.toInt()
        remX = fx - ix
        remY = fy - iy
        if (ix == 0 && iy == 0) return true
        return s.mouseMove(ix, iy)
    }

    private fun click(button: Int): Boolean {
        val s = shizuku() ?: return false
        return s.mouseButtons(button) && s.mouseButtons(0)
    }

    private fun shizuku() = ShizukuBackend.service

    fun statusLine(): String {
        val m = prefs.method
        val backend = if (m.needsShizuku) ShizukuBackend.describe()
        else if (TapService.instance != null) "Bedienungshilfe aktiv" else "Bedienungshilfe AUS"
        return "Verbunden. $backend"
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Fernbedienung aktiv", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notif = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Wristpad aktiv")
            .setContentText("Die Pebble kann blättern und den Zeiger steuern.")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }
}
