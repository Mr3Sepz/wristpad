package io.github.mr3sepz.wristpad

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.util.Base64
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Minimale Umsetzung von "PebbleKit Android Classic" über Broadcast-Intents.
 *
 * Bewusst ohne die alte PebbleKit-Bibliothek (4.0.1): Die registriert ihre
 * Receiver ohne RECEIVER_EXPORTED und stürzt deshalb ab Android 14 ab.
 * Die neue Pebble-App von Core Devices (libpebble3) spricht dieselben Intents.
 */
class PebbleLink(
    private val context: Context,
    private val uuid: UUID,
    private val handler: Handler,
    private val onMessage: (Map<Int, Any>) -> Unit,
) {
    companion object {
        private const val TAG = "PebbleLink"
        const val ACTION_RECEIVE = "com.getpebble.action.app.RECEIVE"
        const val ACTION_ACK = "com.getpebble.action.app.ACK"
        const val ACTION_SEND = "com.getpebble.action.app.SEND"
        const val EXTRA_UUID = "uuid"
        const val EXTRA_TRANSACTION_ID = "transaction_id"
        const val EXTRA_MSG_DATA = "msg_data"
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val msgUuid = readUuid(intent) ?: return
            if (msgUuid != uuid) return
            val tid = intent.getIntExtra(EXTRA_TRANSACTION_ID, -1)
            // Sofort bestätigen: Ohne ACK meldet die Uhr nach einem Timeout
            // "Senden fehlgeschlagen" und schickt nichts Neues.
            ack(tid)
            val json = intent.getStringExtra(EXTRA_MSG_DATA) ?: return
            val data = try {
                parse(json)
            } catch (e: Exception) {
                Log.w(TAG, "Ungültige Nachricht: $json", e)
                return
            }
            handler.post { onMessage(data) }
        }
    }

    fun start() {
        val filter = IntentFilter(ACTION_RECEIVE)
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
    }

    fun stop() {
        try {
            context.unregisterReceiver(receiver)
        } catch (_: IllegalArgumentException) {
        }
    }

    private fun ack(transactionId: Int) {
        context.sendBroadcast(
            Intent(ACTION_ACK).putExtra(EXTRA_TRANSACTION_ID, transactionId)
        )
    }

    /** Statuszeile an die Uhr schicken (max. ~60 Zeichen werden angezeigt). */
    fun sendStatus(text: String) {
        val value = text.take(60)
        val tuple = JSONObject()
            .put("key", Protocol.KEY_STATUS)
            .put("type", "string")
            .put("length", value.toByteArray(Charsets.UTF_8).size + 1)
            .put("value", value)
        context.sendBroadcast(
            Intent(ACTION_SEND)
                .putExtra(EXTRA_UUID, uuid)
                .putExtra(EXTRA_TRANSACTION_ID, -1)
                .putExtra(EXTRA_MSG_DATA, JSONArray().put(tuple).toString())
        )
    }

    @Suppress("DEPRECATION")
    private fun readUuid(intent: Intent): UUID? {
        val raw: Any? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getSerializableExtra(EXTRA_UUID, UUID::class.java)
        } else {
            intent.getSerializableExtra(EXTRA_UUID)
        }
        return when (raw) {
            is UUID -> raw
            is String -> runCatching { UUID.fromString(raw) }.getOrNull()
            else -> null
        }
    }

    /** msg_data ist ein JSON-Array aus {key, type, length, value}. */
    private fun parse(json: String): Map<Int, Any> {
        val out = HashMap<Int, Any>()
        val arr = JSONArray(json)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val key = o.getInt("key")
            out[key] = when (o.getString("type")) {
                "string" -> o.getString("value")
                "bytes" -> Base64.decode(o.getString("value"), Base64.NO_WRAP)
                else -> o.getLong("value") // "int" und "uint"
            }
        }
        return out
    }
}
