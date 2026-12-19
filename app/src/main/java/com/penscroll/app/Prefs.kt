package com.penscroll.app

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("penscroll", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean("enabled", true)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    /** 1..100, default 50 */
    var sensitivity: Int
        get() = sp.getInt("sens", 50)
        set(v) = sp.edit().putInt("sens", v).apply()

    var invert: Boolean
        get() = sp.getBoolean("invert", false)
        set(v) = sp.edit().putBoolean("invert", v).apply()

    /** keep momentum (fling) when releasing the button */
    var fling: Boolean
        get() = sp.getBoolean("fling", false)
        set(v) = sp.edit().putBoolean("fling", v).apply()

    /** pixels per unit of air motion */
    fun multiplier(): Float = 25f * sensitivity
}
