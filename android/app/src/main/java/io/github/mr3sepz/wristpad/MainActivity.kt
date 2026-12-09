package io.github.mr3sepz.wristpad

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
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
import android.widget.Toast

/** Einrichtung und Einstellungen. Bewusst ohne Layout-XML und ohne Bibliotheken. */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var step1: TextView
    private lateinit var step1Help: View
    private lateinit var step2: TextView
    private lateinit var lastAction: TextView
    private val ui = Handler(Looper.getMainLooper())
    private val refresher = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 1000)
        }
    }

    private val pad by lazy { (16 * resources.displayMetrics.density).toInt() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad * 2)
        }

        root.addView(text("Wristpad", 28f, bold = true))
        root.addView(text("Blättern und Pfeiltasten mit der Pebble.", 15f))

        // ---------- Schritt 1 ----------
        root.addView(heading("1. Bedienungshilfe einschalten"))
        step1 = text("", 15f).also { root.addView(it) }
        root.addView(button("Bedienungshilfe öffnen") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        step1Help = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(
                "Lässt sich Wristpad dort nicht einschalten oder ist ausgegraut? " +
                    "Das ist ein Schutz von Android für Apps, die nicht aus dem Play Store kommen:\n" +
                    "• Erst einmal versuchen, Wristpad einzuschalten (Android merkt sich das).\n" +
                    "• Dann unten auf „App-Info öffnen“ tippen.\n" +
                    "• Oben rechts auf ⋮ und „Eingeschränkte Einstellungen zulassen“.\n" +
                    "• Zurück zur Bedienungshilfe und Wristpad einschalten.",
                14f,
            ))
            addView(button("App-Info öffnen") {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            })
        }
        root.addView(step1Help)

        // ---------- Schritt 2 ----------
        root.addView(heading("2. Uhren-App öffnen"))
        step2 = text("", 15f).also { root.addView(it) }

        // ---------- Einstellungen ----------
        root.addView(heading("Umblättern im Modus „Lesen“"))
        val group = RadioGroup(this)
        PageMethod.entries.forEach { m ->
            group.addView(RadioButton(this).apply {
                id = View.generateViewId()
                text = m.label
                isEnabled = m != PageMethod.ARROWS || Prefs.arrowsSupported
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
        val edgeLabel = text("", 14f)
        fun showEdge(v: Int) { edgeLabel.text = "Tipp-Abstand vom Rand: $v %" }
        showEdge(prefs.tapEdgePercent)
        root.addView(edgeLabel)
        root.addView(SeekBar(this).apply {
            max = 28
            progress = prefs.tapEdgePercent - 2
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    showEdge(p + 2)
                    if (fromUser) prefs.tapEdgePercent = p + 2
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })

        // ---------- Maus ----------
        root.addView(heading("Maus (Modus „Maus“ auf der Uhr)"))
        root.addView(text(
            "Wristpad blendet einen eigenen Zeiger ein. Ein Klick ist ein kurzer Tipp an der " +
                "Zeigerspitze, „halten“ ein langer Druck (statt Rechtsklick).",
            14f,
        ))
        root.addView(CheckBox(this).apply {
            text = "Auf externem Bildschirm (DeX), wenn angeschlossen"
            isChecked = prefs.preferExternal
            isEnabled = android.os.Build.VERSION.SDK_INT >= 30
            setOnCheckedChangeListener { _, c ->
                prefs.preferExternal = c
                ControlService.instance?.hideCursor()
            }
        })
        val sensLabel = text("", 14f)
        fun showSens(v: Int) { sensLabel.text = "Zeiger-Geschwindigkeit: %.1f".format(v / 10f) }
        showSens(prefs.mouseSensX10)
        root.addView(sensLabel)
        root.addView(SeekBar(this).apply {
            max = 95
            progress = prefs.mouseSensX10 - 5
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    showSens(p + 5)
                    if (fromUser) prefs.mouseSensX10 = p + 5
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })
        root.addView(button("Zeiger anzeigen") {
            val svc = ControlService.instance
            if (svc == null) {
                Toast.makeText(this, "Erst die Bedienungshilfe einschalten (Schritt 1).", Toast.LENGTH_LONG).show()
            } else if (!svc.showCursor()) {
                Toast.makeText(this, "Zeiger konnte nicht eingeblendet werden.", Toast.LENGTH_LONG).show()
            }
        })
        root.addView(button("Zeiger ausblenden") { ControlService.instance?.hideCursor() })

        // ---------- Test ----------
        root.addView(heading("Ausprobieren ohne Uhr"))
        root.addView(text("Knopf drücken, dann innerhalb von 3 Sekunden zu Readest wechseln.", 14f))
        root.addView(button("In 3 s weiterblättern") { test(Protocol.CMD_NEXT, 0) })
        root.addView(button("In 3 s zurückblättern") { test(Protocol.CMD_PREV, 0) })
        lastAction = text("", 14f).also { root.addView(it) }

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        ui.post(refresher)
    }

    override fun onPause() {
        ui.removeCallbacks(refresher)
        super.onPause()
    }

    private fun refresh() {
        val active = ControlService.instance != null
        step1.text = if (active) "✓ Eingeschaltet" else "✗ Noch aus"
        step1Help.visibility = if (active) View.GONE else View.VISIBLE

        val contact = ControlService.lastWatchContact
        step2.text = when {
            !active -> "Erst Schritt 1 erledigen."
            contact == 0L -> "✗ Noch keine Nachricht. Öffne „Wristpad“ auf der Uhr."
            else -> "✓ Zuletzt gehört: " + DateUtils.getRelativeTimeSpanString(
                contact, System.currentTimeMillis(), DateUtils.SECOND_IN_MILLIS
            )
        }
        lastAction.text = "Letzte Aktion: " + ControlService.lastAction
    }

    private fun test(cmd: Int, arg: Int) {
        val s = ControlService.instance
        if (s == null) {
            Toast.makeText(this, "Erst die Bedienungshilfe einschalten (Schritt 1).", Toast.LENGTH_LONG).show()
            return
        }
        s.simulate(cmd, arg, 3000)
        Toast.makeText(this, "Jetzt zu Readest wechseln …", Toast.LENGTH_SHORT).show()
    }

    private fun text(s: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, pad / 4, 0, pad / 4)
    }

    private fun heading(s: String) = text(s, 19f, bold = true).apply { setPadding(0, pad * 3 / 2, 0, pad / 4) }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
    }
}
