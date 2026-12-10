package io.github.mr3sepz.wristpad

/** Gemeinsame Schnittstelle der beiden Maus-Wege. */
interface Mouse {
    /** Tempo wie bei einer DPI-Taste: 0 = präzise, 1 = normal, 2 = schnell. */
    var speedLevel: Int

    val active: Boolean

    /** Kurzer Text für Uhr und App: wo bzw. wie die Maus gerade arbeitet. */
    val where: String

    /** Diagnose für die App (Bildschirme, gewählte Methode, letzter Fehler). */
    val diagnostics: String

    fun show(): Boolean
    fun hide()
    fun move(dx: Int, dy: Int, sens: Float)
    fun click(): Boolean

    /** Halten auf der Uhr: Overlay = langer Druck, Touchpad = Rechtsklick. */
    fun secondaryClick(): Boolean
    fun scroll(up: Boolean): Boolean
}

/** Faktor für Tempo-Stufe und Beschleunigung, gemeinsam für beide Wege. */
fun speedGain(level: Int, speed: Float): Float {
    val accel = 1f + minOf(speed, 30f) / 15f
    return when (level) {
        0 -> 0.3f           // präzise: langsam, ohne Beschleunigung
        2 -> 2f * accel
        else -> accel
    }
}
