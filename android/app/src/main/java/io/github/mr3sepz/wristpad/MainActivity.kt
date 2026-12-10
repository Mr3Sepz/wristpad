package io.github.mr3sepz.wristpad

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/**
 * Einrichtung und Einstellungen in Karten.
 * Bewusst ohne Layout-XML und ohne Bibliotheken, damit die App klein bleibt.
 */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var step1: StepRow
    private lateinit var step2: StepRow
    private lateinit var step1Help: View
    private lateinit var lastAction: TextView
    private lateinit var mouseInfo: TextView
    private lateinit var touchpadHelp: View
    private val ui = Handler(Looper.getMainLooper())
    private val refresher = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 1000)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun color(id: Int) = getColor(id)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }

        root.addView(header())

        // ---------- Einrichtung ----------
        root.addView(card("Einrichtung") {
            step1 = StepRow(1, "Bedienungshilfe einschalten").also { addView(it.view) }
            addView(primaryButton("Bedienungshilfe öffnen") {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
            step1Help = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(color(R.color.accent_soft), 14)
                setPadding(dp(14), dp(12), dp(14), dp(6))
                addView(body(
                    "Ausgegraut oder gesperrt? Android schützt so Apps, die nicht aus dem " +
                        "Play Store kommen:\n" +
                        "1. Wristpad dort einmal antippen (Android merkt sich das).\n" +
                        "2. „App-Info“ öffnen, oben rechts ⋮ → „Eingeschränkte Einstellungen zulassen“.\n" +
                        "3. Zurück zur Bedienungshilfe und Wristpad einschalten."
                ))
                addView(secondaryButton("App-Info öffnen") {
                    startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                    )
                })
            }.also { addView(it, marginTop(8)) }
            step2 = StepRow(2, "Wristpad auf der Uhr öffnen").also { addView(it.view, marginTop(14)) }
        })

        // ---------- Lesen ----------
        root.addView(card("Umblättern", "Modus „Lesen“ auf der Uhr") {
            val group = RadioGroup(context)
            PageMethod.entries.forEach { m ->
                group.addView(RadioButton(context).apply {
                    id = View.generateViewId()
                    text = m.label
                    textSize = 15f
                    setTextColor(color(R.color.text))
                    buttonTintList = ColorStateList.valueOf(color(R.color.accent))
                    isEnabled = m != PageMethod.ARROWS || Prefs.arrowsSupported
                    isChecked = prefs.method == m
                    setOnCheckedChangeListener { _, checked -> if (checked) prefs.method = m }
                })
            }
            addView(group)
            addView(checkBox("Richtung umkehren", prefs.invert) { prefs.invert = it })
            addView(slider("Tipp-Abstand vom Rand", 2, 30, prefs.tapEdgePercent, { "$it %" }) {
                prefs.tapEdgePercent = it
            })
        })

        // ---------- Maus ----------
        root.addView(card("Maus", "Modus „Maus“ auf der Uhr (Touchscreen)") {
            val methods = RadioGroup(context)
            MouseMethod.entries.forEach { m ->
                methods.addView(RadioButton(context).apply {
                    id = View.generateViewId()
                    text = m.label
                    textSize = 15f
                    setTextColor(color(R.color.text))
                    buttonTintList = ColorStateList.valueOf(color(R.color.accent))
                    isChecked = prefs.mouseMethod == m
                    setOnCheckedChangeListener { _, checked ->
                        if (checked) {
                            ControlService.instance?.hideCursor()
                            prefs.mouseMethod = m
                        }
                    }
                })
            }
            addView(methods)
            touchpadHelp = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(color(R.color.accent_soft), 14)
                setPadding(dp(14), dp(12), dp(14), dp(10))
                addView(body(
                    "So geht's mit dem echten DeX-Zeiger:\n" +
                        "1. DeX am Monitor starten.\n" +
                        "2. Auf dem Handy die DeX-Benachrichtigung öffnen und „Handy als Touchpad verwenden“ wählen.\n" +
                        "3. Auf der Uhr in den Modus „Maus“ wechseln.\n" +
                        "Wristpad legt dann einen virtuellen Finger auf das Touchpad. Halten auf der Uhr ist " +
                        "ein Rechtsklick, Up/Down scrollen mit zwei Fingern. Das Handy dabei nicht berühren."
                ))
            }.also { addView(it, marginTop(8)) }
            addView(body(
                "Auf der Uhr wechselt ein Doppelklick auf Select das Tempo: präzise, normal, schnell."
            ), marginTop(8))
            addView(checkBox(
                "Zeiger auf externem Bildschirm (DeX), wenn angeschlossen",
                prefs.preferExternal,
                enabled = Build.VERSION.SDK_INT >= 30,
            ) {
                prefs.preferExternal = it
                ControlService.instance?.hideCursor()
            })
            addView(slider("Grundgeschwindigkeit", 5, 100, prefs.mouseSensX10, { "%.1f".format(it / 10f) }) {
                prefs.mouseSensX10 = it
            })
            addView(buttonRow(
                primaryButton("Zeiger testen") {
                    val svc = ControlService.instance
                    when {
                        svc == null -> toast("Erst die Bedienungshilfe einschalten.")
                        !svc.showCursor() -> toast("Zeiger konnte nicht eingeblendet werden.")
                    }
                },
                secondaryButton("Ausblenden") { ControlService.instance?.hideCursor() },
            ))
            mouseInfo = caption("").also { addView(it, marginTop(10)) }
        })

        // ---------- Test ----------
        root.addView(card("Ausprobieren", "Ohne Uhr: Knopf drücken, dann innerhalb von 3 s zu Readest wechseln") {
            addView(buttonRow(
                secondaryButton("◀ Zurück") { test(Protocol.CMD_PREV) },
                primaryButton("Weiter ▶") { test(Protocol.CMD_NEXT) },
            ))
            lastAction = caption("").also { addView(it, marginTop(8)) }
        })

        root.addView(caption(
            "Version ${BuildConfig.VERSION_NAME} · github.com/Mr3Sepz/wristpad\n" +
                "Wristpad liest keine Bildschirminhalte und hat keinen Internetzugriff."
        ).apply { gravity = Gravity.CENTER }, marginTop(4))

        val scroll = ScrollView(this).apply {
            addView(root)
            // Android 15 zeichnet randlos: Platz für Status- und Navigationsleiste lassen.
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
                insets
            }
        }
        setContentView(scroll)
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
        step1.set(active, if (active) "Eingeschaltet" else "Noch aus")
        step1Help.visibility = if (active) View.GONE else View.VISIBLE

        val contact = ControlService.lastWatchContact
        when {
            !active -> step2.set(null, "Erst Schritt 1 erledigen")
            contact == 0L -> step2.set(false, "Noch keine Nachricht von der Uhr")
            else -> step2.set(
                true,
                "Verbunden · zuletzt " + DateUtils.getRelativeTimeSpanString(
                    contact, System.currentTimeMillis(), DateUtils.SECOND_IN_MILLIS
                )
            )
        }
        lastAction.text = "Letzte Aktion: " + ControlService.lastAction
        touchpadHelp.visibility = if (prefs.mouseMethod == MouseMethod.TOUCHPAD) View.VISIBLE else View.GONE
        mouseInfo.text = "Diagnose\n" + (ControlService.instance?.mouseDiagnostics ?: "Bedienungshilfe aus")
    }

    private fun test(cmd: Int) {
        val s = ControlService.instance
        if (s == null) {
            toast("Erst die Bedienungshilfe einschalten.")
            return
        }
        s.simulate(cmd, 0, 3000)
        toast("Jetzt zu Readest wechseln …")
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    // ------------------------------------------------------------------
    // Bausteine
    // ------------------------------------------------------------------

    private fun header() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(8), dp(4), dp(16))
        addView(ImageView(context).apply { setImageResource(R.mipmap.ic_launcher) },
            LinearLayout.LayoutParams(dp(56), dp(56)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
            addView(TextView(context).apply {
                text = "Wristpad"
                textSize = 28f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(color(R.color.text))
            })
            addView(TextView(context).apply {
                text = "Blättern, Pfeiltasten und Zeiger mit der Pebble"
                textSize = 14f
                setTextColor(color(R.color.text2))
            })
        })
    }

    private fun card(title: String, subtitle: String? = null, content: LinearLayout.() -> Unit) =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(color(R.color.card), 20, stroke = color(R.color.card_stroke))
            setPadding(dp(16), dp(14), dp(16), dp(16))
            addView(TextView(context).apply {
                text = title
                textSize = 19f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(color(R.color.text))
            })
            if (subtitle != null) addView(caption(subtitle))
            addView(View(context), LinearLayout.LayoutParams(1, dp(8)))
            content()
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }

    private fun body(s: String) = TextView(this).apply {
        text = s
        textSize = 14f
        setLineSpacing(0f, 1.15f)
        setTextColor(color(R.color.text))
        setPadding(0, dp(2), 0, dp(6))
    }

    private fun caption(s: String) = TextView(this).apply {
        text = s
        textSize = 13f
        setTextColor(color(R.color.text2))
    }

    private fun rounded(fill: Int, radiusDp: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun primaryButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        setTextColor(0xFFFFFFFF.toInt())
        background = rounded(color(R.color.accent), 24)
        stateListAnimator = null
        minHeight = dp(46)
        setOnClickListener { onClick() }
        layoutParams = marginTop(8)
    }

    private fun secondaryButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        setTextColor(color(R.color.accent))
        background = rounded(0, 24, stroke = color(R.color.accent))
        stateListAnimator = null
        minHeight = dp(46)
        setOnClickListener { onClick() }
        layoutParams = marginTop(8)
    }

    private fun buttonRow(vararg buttons: Button) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        buttons.forEachIndexed { i, b ->
            addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                topMargin = dp(8)
                if (i > 0) marginStart = dp(10)
            })
        }
    }

    private fun checkBox(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) =
        CheckBox(this).apply {
            text = label
            textSize = 15f
            setTextColor(color(R.color.text))
            buttonTintList = ColorStateList.valueOf(color(R.color.accent))
            isChecked = checked
            isEnabled = enabled
            setOnCheckedChangeListener { _, c -> onChange(c) }
        }

    private fun slider(
        label: String,
        min: Int,
        max: Int,
        value: Int,
        fmt: (Int) -> String,
        onChange: (Int) -> Unit,
    ) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, 0)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(TextView(context).apply {
            text = label
            textSize = 15f
            setTextColor(color(R.color.text))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val valueView = TextView(context).apply {
            text = fmt(value)
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.accent))
        }
        row.addView(valueView)
        addView(row)
        addView(SeekBar(context).apply {
            this.max = max - min
            progress = value - min
            progressTintList = ColorStateList.valueOf(color(R.color.accent))
            thumbTintList = ColorStateList.valueOf(color(R.color.accent))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    valueView.text = fmt(p + min)
                    if (fromUser) onChange(p + min)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }, marginTop(4))
    }

    private fun marginTop(v: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(v) }

    /** Ein Einrichtungsschritt: runder Status-Punkt, Titel, Zustand. */
    private inner class StepRow(number: Int, title: String) {
        private val numberText = number.toString()
        private val badge = TextView(this@MainActivity).apply {
            text = numberText
            textSize = 15f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
        }
        private val state = caption("")
        val view: View = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(badge, LinearLayout.LayoutParams(dp(30), dp(30)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
                addView(TextView(context).apply {
                    text = title
                    textSize = 16f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(color(R.color.text))
                })
                addView(state)
            })
        }

        /** ok = true: erledigt, false: offen, null: noch nicht dran. */
        fun set(ok: Boolean?, text: String) {
            val c = when (ok) {
                true -> color(R.color.ok)
                false -> color(R.color.bad)
                null -> color(R.color.neutral)
            }
            badge.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(c)
            }
            badge.text = if (ok == true) "✓" else numberText
            state.text = text
            state.setTextColor(if (ok == false) c else color(R.color.text2))
        }
    }
}
