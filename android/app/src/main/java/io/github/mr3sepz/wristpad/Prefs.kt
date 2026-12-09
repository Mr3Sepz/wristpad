package io.github.mr3sepz.wristpad

import android.content.Context

/** Wie wird umgeblättert? */
enum class PageMethod(val label: String, val needsShizuku: Boolean) {
    TAP("Tippen an den Rand (Bedienungshilfe, ohne ADB)", false),
    ARROWS("Pfeiltasten links/rechts (Shizuku)", true),
    PAGE_KEYS("Bild↑ / Bild↓ (Shizuku)", true),
    VOLUME("Lautstärketasten (Shizuku, Readest-Option nötig)", true),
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

    /** Tap-Position vom Rand in Prozent der Bildschirmbreite (z. B. 8 = 8 % vom Rand). */
    var tapEdgePercent: Int
        get() = sp.getInt("tapEdge", 8)
        set(v) = sp.edit().putInt("tapEdge", v).apply()

    /** Mausempfindlichkeit ×10 (30 = Faktor 3,0). */
    var sensitivityX10: Int
        get() = sp.getInt("sens", 30)
        set(v) = sp.edit().putInt("sens", v).apply()

    /** Beschleunigung ×10 (0 = linear). */
    var accelX10: Int
        get() = sp.getInt("accel", 10)
        set(v) = sp.edit().putInt("accel", v).apply()

    var invertScroll: Boolean
        get() = sp.getBoolean("invertScroll", false)
        set(v) = sp.edit().putBoolean("invertScroll", v).apply()
}
