package com.penscroll.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import kotlin.math.abs

/**
 * Hold the S Pen button and move the pen up/down in the air:
 * a virtual finger is pressed on the screen and follows the pen 1:1
 * (times the sensitivity), so the page scrolls exactly as fast or slow
 * as the hand moves. Release the button -> finger lifts.
 */
class ScrollService : AccessibilityService(), PenLink.Callback {

    companion object {
        var running: ScrollService? = null
            private set
        private const val SEG_MS = 16L          // one segment of the virtual finger
        private const val HOLD_MS = 35L         // still finger before lift -> no fling
        private const val START_PX = 28f        // movement needed before touching (> touch slop)
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs

    private var buttonDown = false
    private var acc = 0f                 // pending pixels to move
    private var stroke: GestureDescription.StrokeDescription? = null
    private var inFlight = false
    private var x = 0f
    private var y = 0f
    private var top = 0f
    private var bottom = 0f
    private var lifting = false
    private var vel = 0f                 // finger speed, px per ms
    private var lastSegAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        running = this
        prefs = Prefs(this)
        PenLink.callback = this
        if (prefs.enabled) PenLink.connect(this)
        StatusBus.notifyChanged()
    }

    override fun onDestroy() {
        running = null
        if (PenLink.callback === this) PenLink.callback = null
        PenLink.disconnect()
        StatusBus.notifyChanged()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun reconnect() {
        if (prefs.enabled) PenLink.connect(this) else PenLink.disconnect()
    }

    // ---------- pen events ----------

    override fun onState(connected: Boolean, message: String) {}

    override fun onButton(down: Boolean) {
        if (!prefs.enabled) return
        if (down && !buttonDown) {
            buttonDown = true
            acc = 0f
            vel = 0f
            PenLink.startMotion()
        } else if (!down && buttonDown) {
            buttonDown = false
            PenLink.stopMotion()
            if (stroke != null && !inFlight) nextSegment()
            // if a segment is in flight, its completion finishes the glide and lifts
        }
    }

    override fun onMotion(dx: Float, dy: Float) {
        if (!buttonDown) return
        var d = -dy * prefs.multiplier()   // pen up -> finger up
        if (prefs.invert) d = -d
        acc += d
        if (stroke == null && !inFlight && abs(acc) >= START_PX) beginTouch()
    }

    // ---------- virtual finger ----------

    private fun screen(): Pair<Float, Float> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (android.os.Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            b.width().toFloat() to b.height().toFloat()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels.toFloat() to dm.heightPixels.toFloat()
        }
    }

    private fun beginTouch() {
        val (w, h) = screen()
        x = w / 2f
        top = h * 0.06f
        bottom = h * 0.94f
        // start on the side that gives the most travel in the moving direction
        y = if (acc < 0) h * 0.90f else h * 0.10f
        lastSegAt = 0L
        val p = Path().apply { moveTo(x, y); lineTo(x, y) }
        val s = GestureDescription.StrokeDescription(p, 0, 1, true)
        dispatch(s)
    }

    private fun nextSegment() {
        val prev = stroke ?: return
        // Speed-based smoothing: the finger keeps a steady speed and eases
        // toward the pen, instead of jumping each time a pen packet arrives.
        val now = android.os.SystemClock.uptimeMillis()
        val dt = (if (lastSegAt == 0L) SEG_MS else now - lastSegAt).coerceIn(8L, 60L).toFloat()
        lastSegAt = now
        val lag = prefs.lagMs()
        val want = acc / lag
        vel += (want - vel) * (dt / (lag * 0.5f)).coerceAtMost(1f)
        var move = vel * dt
        if (move * acc <= 0f) { move = 0f; vel *= 0.5f }      // never move against the pen
        else if (abs(move) > abs(acc)) { move = acc }          // never overshoot
        if (abs(acc) < 0.6f && !buttonDown) move = acc
        acc -= move
        if (!buttonDown && abs(acc) < 0.6f && abs(move) < 0.6f) { vel = 0f; lift(); return }
        var ny = y + move
        var clutch = false
        if (ny < top) { ny = top; clutch = true }
        if (ny > bottom) { ny = bottom; clutch = true }
        if (clutch) acc += (y + move) - ny   // keep the part we couldn't move yet
        val p = Path().apply { moveTo(x, y); lineTo(x, ny) }
        y = ny
        if (clutch) {
            // reached screen edge: lift quietly and re-grab on the other side
            dispatch(prev.continueStroke(p, 0, SEG_MS, true)) { holdAndLift(regrab = true) }
            return
        }
        dispatch(prev.continueStroke(p, 0, SEG_MS, true))
    }

    private fun lift() {
        if (stroke == null) return
        if (prefs.fling) {
            // last real movement already happened; lift right away keeps momentum
            val p = Path().apply { moveTo(x, y); lineTo(x, y + 0.5f) }
            dispatch(stroke!!.continueStroke(p, 0, 1, false)) { reset() }
        } else {
            holdAndLift(regrab = false)
        }
    }

    private fun holdAndLift(regrab: Boolean) {
        val prev = stroke ?: return
        lifting = true
        val hold = Path().apply { moveTo(x, y); lineTo(x, y) }
        dispatch(prev.continueStroke(hold, 0, HOLD_MS, false)) {
            reset()
            if (regrab && buttonDown && abs(acc) >= 1f) beginTouch()
            else if (!regrab) acc = 0f
        }
    }

    private fun reset() {
        stroke = null
        inFlight = false
        lifting = false
    }

    private fun dispatch(s: GestureDescription.StrokeDescription, after: (() -> Unit)? = null) {
        stroke = s
        inFlight = true
        val g = GestureDescription.Builder().addStroke(s).build()
        val ok = dispatchGesture(g, object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                inFlight = false
                if (after != null) { after(); return }
                if (lifting) return
                if (!s.willContinue()) { reset(); return }
                nextSegment()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                // user touched the screen, or system cancelled: start fresh
                reset()
                acc = 0f
            }
        }, main)
        if (!ok) reset()
    }
}
