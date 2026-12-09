package io.github.mr3sepz.wristpad

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateUtils
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import io.github.mr3sepz.wristpad.backend.ShizukuBackend
import io.github.mr3sepz.wristpad.backend.TapService

/** Einfache Einstellungsseite, bewusst ohne Layout-XML und ohne AndroidX. */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var statusView: TextView
    private val ui = Handler(Looper.getMainLooper())
    private val refresher = object : Runnable {
        override fun run() {
            refreshStatus()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        ShizukuBackend.init()

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        fun heading(text: String) = root.addView(TextView(this).apply {
            this.text = text
            textSize = 18f
            setPadding(0, pad, 0, pad / 3)
        })

        fun button(text: String, onClick: () -> Unit) = root.addView(Button(this).apply {
            this.text = text
            setOnClickListener { onClick() }
        })

        root.addView(TextView(this).apply {
            text = "Wristpad"
            textSize = 26f
        })
        statusView = TextView(this).apply { textSize = 14f; setPadding(0, pad / 2, 0, 0) }
        root.addView(statusView)

        heading("Dienst")
        button("Fernbedienung starten") { RemoteService.start(this) }
        button("Fernbedienung stoppen") { RemoteService.stop(this) }

        heading("Blättern")
        val group = RadioGroup(this)
        PageMethod.entries.forEach { m ->
            group.addView(RadioButton(this).apply {
                id = View.generateViewId()
                text = m.label
                isChecked = prefs.method == m
                setOnCheckedChangeListener { _, checked -> if (checked) prefs.method = m }
            })
        }
        root.addView(group)
        root.addView(CheckBox(this).apply {
            text = "Richtung umkehren"
            isChecked = prefs.invert
            setOnCheckedChangeListener { _, c -> prefs.invert = c }
        })
        slider(root, "Tap-Abstand vom Rand: %d %%", 2, 30, prefs.tapEdgePercent) { prefs.tapEdgePercent = it }
        button("Test: in 3 s weiterblättern (jetzt zu Readest wechseln)") {
            RemoteService.instance?.simulate(Protocol.CMD_NEXT, 3000)
                ?: toastStatus("Erst die Fernbedienung starten.")
        }

        heading("Maus (DeX)")
        slider(root, "Empfindlichkeit: %s", 5, 100, prefs.sensitivityX10, ::tenth) { prefs.sensitivityX10 = it }
        slider(root, "Beschleunigung: %s", 0, 40, prefs.accelX10, ::tenth) { prefs.accelX10 = it }
        root.addView(CheckBox(this).apply {
            text = "Scrollrichtung umkehren"
            isChecked = prefs.invertScroll
            setOnCheckedChangeListener { _, c -> prefs.invertScroll = c }
        })
        button("Virtuelle Maus/Tastatur entfernen") { RemoteService.instance?.releaseDevices() }

        heading("Einrichtung")
        button("Bedienungshilfe öffnen (für „Tippen an den Rand“)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        button("Shizuku-Berechtigung anfragen") {
            if (!ShizukuBackend.isRunning()) toastStatus("Shizuku läuft nicht. Erst in der Shizuku-App starten.")
            else ShizukuBackend.requestPermission()
        }
        root.addView(TextView(this).apply {
            text = HELP
            textSize = 13f
            setPadding(0, pad, 0, 0)
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        ShizukuBackend.bindIfAllowed()
        ui.post(refresher)
    }

    override fun onPause() {
        ui.removeCallbacks(refresher)
        super.onPause()
    }

    private fun refreshStatus() {
        val contact = RemoteService.lastWatchContact
        val watch = if (contact == 0L) "noch nie"
        else DateUtils.getRelativeTimeSpanString(contact, System.currentTimeMillis(), DateUtils.SECOND_IN_MILLIS)
        statusView.text = buildString {
            append("Dienst: ").append(if (RemoteService.running) "läuft" else "gestoppt").append('\n')
            append("Letzte Nachricht der Uhr: ").append(watch).append('\n')
            append("Letzte Aktion: ").append(RemoteService.lastAction).append('\n')
            append("Bedienungshilfe: ").append(if (TapService.instance != null) "aktiv" else "aus").append('\n')
            append(ShizukuBackend.describe())
        }
    }

    private fun toastStatus(text: String) {
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun tenth(v: Int): String = "%.1f".format(v / 10f)

    private fun slider(
        root: LinearLayout,
        label: String,
        min: Int,
        max: Int,
        value: Int,
        fmt: (Int) -> Any = { it },
        onChange: (Int) -> Unit,
    ) {
        val tv = TextView(this).apply { text = String.format(label, fmt(value)) }
        val sb = SeekBar(this).apply {
            this.max = max - min
            progress = value - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = p + min
                    tv.text = String.format(label, fmt(v))
                    if (fromUser) onChange(v)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        root.addView(tv)
        root.addView(sb)
    }

    private companion object {
        const val HELP = """So geht's:
1. Wristpad-App auf der Pebble installieren (watch/), diese App starten und „Fernbedienung starten“.
2. Blättern ohne ADB: „Tippen an den Rand“ wählen und unter Bedienungshilfe „Wristpad Blättern“ einschalten.
3. Tasten und Maus: Shizuku installieren, per Wireless Debugging starten, hier die Berechtigung erteilen. Die Maus funktioniert dann auch in DeX.
4. Kommt nichts an? In der Pebble-App unter den Berechtigungen der Uhren-App PebbleKit/Companion-Kommunikation erlauben."""
    }
}
