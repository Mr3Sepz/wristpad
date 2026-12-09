package io.github.mr3sepz.wristpad.backend

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import io.github.mr3sepz.wristpad.BuildConfig
import io.github.mr3sepz.wristpad.IInputService
import rikka.shizuku.Shizuku

/** Verbindet die App mit dem InputService, der über Shizuku mit Shell-Rechten läuft. */
object ShizukuBackend {
    private const val TAG = "ShizukuBackend"
    const val PERMISSION_REQUEST_CODE = 4711

    @Volatile
    var service: IInputService? = null
        private set

    @Volatile
    var shellStatus: String = ""
        private set

    private var bound = false

    private val args: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(BuildConfig.APPLICATION_ID, InputService::class.java.name))
            .daemon(false)
            .processNameSuffix("input")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder == null || !binder.pingBinder()) return
            val s = IInputService.Stub.asInterface(binder)
            service = s
            shellStatus = runCatching { s.status() }.getOrDefault("?")
            Log.i(TAG, "InputService verbunden: $shellStatus")
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            bound = false
        }
    }

    private val binderReceived = Shizuku.OnBinderReceivedListener { bindIfAllowed() }
    private val binderDead = Shizuku.OnBinderDeadListener {
        service = null
        bound = false
    }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code == PERMISSION_REQUEST_CODE && result == PackageManager.PERMISSION_GRANTED) bindIfAllowed()
    }

    private var initialized = false

    fun init() {
        if (initialized) return
        initialized = true
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addRequestPermissionResultListener(permissionResult)
    }

    fun shutdown() {
        initialized = false
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDead)
        Shizuku.removeRequestPermissionResultListener(permissionResult)
        if (bound) {
            runCatching { Shizuku.unbindUserService(args, connection, true) }
        }
        bound = false
        service = null
    }

    fun isRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasPermission(): Boolean = isRunning() && !Shizuku.isPreV11() &&
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    fun requestPermission() {
        if (isRunning() && !hasPermission()) Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
    }

    fun bindIfAllowed() {
        if (bound || !hasPermission()) return
        try {
            Shizuku.bindUserService(args, connection)
            bound = true
        } catch (e: Exception) {
            Log.e(TAG, "bindUserService", e)
        }
    }

    fun describe(): String = when {
        !isRunning() -> "Shizuku läuft nicht"
        !hasPermission() -> "Shizuku: Berechtigung fehlt"
        service == null -> "Shizuku: verbinde ..."
        else -> "Shizuku bereit ($shellStatus)"
    }
}
