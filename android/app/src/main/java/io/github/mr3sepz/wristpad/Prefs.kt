package io.github.mr3sepz.wristpad

import android.content.Context
import android.os.Build

/** Wie wird im Lese-Modus umgeblättert? */
enum class PageMethod(val label: String) {
    TAP("An den Rand tippen (funktioniert fast überall)"),
    SWIPE("Wischen"),
    ARROWS("Pfeiltasten links/rechts (ab Android 13)"),
}

/** Wie wird im Modus „Maus“ gesteuert? */
enum class MouseMethod(val label: String) {
    OVERLAY("Eigener Zeiger (Handy oder DeX-Bildschirm)"),
    TOUCHPAD("Echter DeX-Mauszeiger über das DeX-Touchpad (experimentell)"),
}

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("wristpad", Context.MODE_PRIVATE)

    var method: PageMethod
        get() = runCatching { PageMethod.valueOf(sp.getString("method", null) ?: "") }
            .getOrDefault(PageMethod.TAP)
        set(v) = sp.edit().putString("method", v.name).apply()

    var invert: Boolean
        get() = sp.getBoolean("invert", false)
        set(v) = sp.edit().putBoolean("invert", v).apply()

    /** Tap-Position vom Rand in Prozent der Bildschirmbreite. */
    var tapEdgePercent: Int
        get() = sp.getInt("tapEdge", 8)
        set(v) = sp.edit().putInt("tapEdge", v).apply()

    /** Zeiger-Empfindlichkeit ×10 (40 = 1 mm auf der Uhr ≈ 4 Bildschirm-Pixel pro Uhr-Pixel). */
    var mouseSensX10: Int
        get() = sp.getInt("mouseSens", 40)
        set(v) = sp.edit().putInt("mouseSens", v).apply()

    /** Zeiger auf einem externen Bildschirm (DeX) zeigen, wenn einer angeschlossen ist. */
    var preferExternal: Boolean
        get() = sp.getBoolean("preferExternal", true)
        set(v) = sp.edit().putBoolean("preferExternal", v).apply()

    var mouseMethod: MouseMethod
        get() = runCatching { MouseMethod.valueOf(sp.getString("mouseMethod", null) ?: "") }
            .getOrDefault(MouseMethod.OVERLAY)
        set(v) = sp.edit().putString("mouseMethod", v.name).apply()

    companion object {
        val arrowsSupported: Boolean get() = Build.VERSION.SDK_INT >= 33
    }
}
