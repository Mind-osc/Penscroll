package com.penscroll.app

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var status: TextView
    private lateinit var accBtn: Button
    private val gap by lazy { dp(16) }
    private val refresh: () -> Unit = { runOnUiThread { updateStatus() } }

    private val bg = Color.parseColor("#111318")
    private val card = Color.parseColor("#1C1F26")
    private val accent = Color.parseColor("#FFB547")
    private val textMain = Color.parseColor("#F2F2F2")
    private val textDim = Color.parseColor("#A0A4AD")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.statusBarColor = bg
        window.navigationBarColor = bg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(gap, gap * 2, gap, gap)
        }
        val scroll = ScrollView(this).apply { setBackgroundColor(bg); addView(root) }

        root.add(TextView(this).apply {
            text = "Penscroll"
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(textMain)
        })
        root.add(text("Κράτα πατημένο το κουμπί της πένας και κούνα την πάνω/κάτω στον αέρα. Η σελίδα ακολουθεί το χέρι σου: γρήγορα → γρήγορα, αργά → αργά.", textDim, 15f))

        // status card
        status = text("", textMain, 15f)
        root.add(cardOf(status))

        accBtn = button("") { openAccessibility() }
        root.add(accBtn)
        root.add(button("Επανασύνδεση με S Pen") {
            ScrollService.running?.reconnect() ?: PenLink.connect(this)
            updateStatus()
        })

        // settings card
        val settings = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        settings.add(switch("Ενεργό", prefs.enabled) {
            prefs.enabled = it
            ScrollService.running?.reconnect()
            updateStatus()
        }, first = true)

        settings.add(slider("Ταχύτητα", prefs.sensitivity, 1) { prefs.sensitivity = it })
        settings.add(slider("Ομαλότητα", prefs.smoothness, 0) { prefs.smoothness = it })
        settings.add(switch("Ανάποδη φορά", prefs.invert) { prefs.invert = it })
        settings.add(switch("Συνέχεια κύλισης όταν αφήνεις το κουμπί", prefs.fling) { prefs.fling = it })
        root.add(cardOf(settings))

        root.add(text("Σημείωση: πρέπει να είναι ανοιχτό το Ρυθμίσεις → Προηγμένες λειτουργίες → S Pen → Air actions. Αν πυροδοτούνται και οι κινήσεις της Samsung (Anywhere actions), κλείσε τες.", textDim, 13f))

        // test area
        root.add(text("Δοκιμή — κύλισε εδώ:", textMain, 15f))
        for (i in 1..80) {
            root.add(text("Γραμμή $i", if (i % 10 == 0) accent else textDim, 17f))
        }

        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        StatusBus.add(refresh)
        if (prefs.enabled && ScrollService.running != null && !PenLink.connected) PenLink.connect(this)
        updateStatus()
    }

    override fun onPause() {
        StatusBus.remove(refresh)
        super.onPause()
    }

    private fun updateStatus() {
        val svc = ScrollService.running != null || isAccessibilityOn()
        accBtn.text = if (svc) "Προσβασιμότητα: ενεργή ✓" else "Ενεργοποίησε την προσβασιμότητα"
        val pen = PenLink.lastMessage
        status.text = buildString {
            append(if (svc) "● Υπηρεσία: ενεργή" else "○ Υπηρεσία: ανενεργή")
            append("\n")
            append(if (PenLink.connected) "● S Pen: $pen" else "○ S Pen: $pen")
        }
    }

    private fun isAccessibilityOn(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(this, ScrollService::class.java).flattenToString()
        val sp = TextUtils.SimpleStringSplitter(':'); sp.setString(enabled)
        while (sp.hasNext()) if (sp.next().equals(me, true)) return true
        return false
    }

    private fun openAccessibility() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    // ---------- small UI helpers (all gaps = 16dp) ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun LinearLayout.add(v: View, first: Boolean = false) {
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        if (childCount > 0 && !first) lp.topMargin = gap
        addView(v, lp)
    }

    private fun text(s: String, color: Int, size: Float) = TextView(this).apply {
        text = s; setTextColor(color); textSize = size
        setLineSpacing(0f, 1.15f)
    }

    private fun cardOf(v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(gap, gap, gap, gap)
        background = GradientDrawable().apply { setColor(card); cornerRadius = dp(16).toFloat() }
        addView(v)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        setTextColor(bg)
        gravity = Gravity.CENTER
        background = GradientDrawable().apply { setColor(accent); cornerRadius = dp(16).toFloat() }
        setPadding(gap, gap, gap, gap)
        setOnClickListener { onClick() }
    }

    /** label + seekbar as one block (label sits 8dp above the bar, same in every block) */
    private fun slider(label: String, value: Int, min: Int, onChange: (Int) -> Unit): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val t = text("$label: $value", textMain, 15f)
        box.addView(t)
        box.addView(SeekBar(this).apply {
            max = 100 - min
            progress = value - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = p + min; t.text = "$label: $v"; onChange(v)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        return box
    }

    @Suppress("DEPRECATION")
    private fun switch(label: String, on: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        textSize = 15f
        setTextColor(textMain)
        isChecked = on
        setOnCheckedChangeListener { _, c -> onChange(c) }
    }
}
