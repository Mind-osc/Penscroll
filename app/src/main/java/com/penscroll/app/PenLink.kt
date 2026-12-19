package com.penscroll.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.samsung.android.sdk.penremote.ISPenRemoteService
import com.samsung.android.sdk.penremote.ISpenEventListener
import com.samsung.android.sdk.penremote.SpenEvent

/**
 * Connection to Samsung's S Pen remote service (Air actions / Bluetooth S Pen).
 * Button events: values[1] == 0 -> down, else up.
 * Air motion events: values[1] = dx, values[2] = dy.
 */
object PenLink {
    private const val TAG = "PenLink"
    private const val PKG = "com.samsung.android.service.aircommand"
    private const val CLS = "com.samsung.android.service.aircommand.remotespen.external.RemoteSpenBindingService"
    private const val TYPE_BUTTON = 0
    private const val TYPE_AIR_MOTION = 1

    interface Callback {
        fun onButton(down: Boolean)
        fun onMotion(dx: Float, dy: Float)
        fun onState(connected: Boolean, message: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private var service: ISPenRemoteService? = null
    private var bound = false
    private var appContext: Context? = null
    var callback: Callback? = null
    var connected = false
        private set
    var lastMessage = "Δεν έχει συνδεθεί"
        private set
    private var motionRegistered = false
    private var buttonRegistered = false

    private val buttonListener = object : ISpenEventListener.Stub() {
        override fun onEvent(event: SpenEvent?) {
            val v = event?.values ?: return
            if (v.size < 2) return
            val down = v[1].toInt() == 0
            main.post { callback?.onButton(down) }
        }
    }

    private val motionListener = object : ISpenEventListener.Stub() {
        override fun onEvent(event: SpenEvent?) {
            val v = event?.values ?: return
            if (v.size < 3) return
            val dx = v[1]; val dy = v[2]
            main.post { callback?.onMotion(dx, dy) }
        }
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder == null) { setState(false, "Η σύνδεση απέτυχε"); return }
            service = ISPenRemoteService.Stub.asInterface(binder)
            // Small delay helps the Samsung service settle before registering
            main.postDelayed({ registerButton() }, 300)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            buttonRegistered = false
            motionRegistered = false
            setState(false, "Αποσυνδέθηκε (πένα στη θήκη ή Air actions κλειστά;)")
        }
    }

    fun isSamsung(): Boolean =
        android.os.Build.MANUFACTURER.equals("samsung", true)

    fun connect(context: Context) {
        if (service != null && buttonRegistered) { setState(true, "Συνδεδεμένο"); return }
        val app = context.applicationContext
        appContext = app
        if (!isSamsung()) { setState(false, "Δουλεύει μόνο σε Samsung με S Pen"); return }
        try {
            app.packageManager.getApplicationInfo(PKG, 0)
        } catch (e: Exception) {
            setState(false, "Δεν βρέθηκε η υπηρεσία Air actions της Samsung"); return
        }
        if (bound) { if (service != null) registerButton(); return }
        val intent = Intent().apply {
            setClassName(PKG, CLS)
            putExtra("binderType", 2)
            putExtra("clientVersion", 16777217)
            putExtra("clientPackageName", app.packageName)
        }
        try {
            bound = app.bindService(intent, conn, Context.BIND_AUTO_CREATE)
            if (!bound) setState(false, "Η Samsung αρνήθηκε τη σύνδεση. Άνοιξε Air actions στις ρυθμίσεις S Pen")
            else setState(false, "Σύνδεση…")
        } catch (e: SecurityException) {
            Log.e(TAG, "bind", e)
            setState(false, "Η Samsung δεν επιτρέπει σύνδεση: ${e.message}")
        }
    }

    private fun registerButton() {
        val s = service ?: return
        try {
            if (!buttonRegistered) {
                s.registerSpenEventListener(TYPE_BUTTON, buttonListener)
                buttonRegistered = true
            }
            setState(true, "Συνδεδεμένο")
        } catch (e: Exception) {
            Log.e(TAG, "register button", e)
            setState(false, "Σφάλμα κουμπιού: ${e.message}")
        }
    }

    fun startMotion() {
        val s = service ?: return
        if (motionRegistered) return
        try {
            s.registerSpenEventListener(TYPE_AIR_MOTION, motionListener)
            motionRegistered = true
        } catch (e: Exception) {
            Log.e(TAG, "register motion", e)
            setState(false, "Σφάλμα κίνησης: ${e.message}")
        }
    }

    fun stopMotion() {
        val s = service ?: return
        if (!motionRegistered) return
        try { s.unregisterSpenEventListener(TYPE_AIR_MOTION, motionListener) } catch (_: Exception) {}
        motionRegistered = false
    }

    fun disconnect() {
        stopMotion()
        val s = service
        if (s != null && buttonRegistered) {
            try { s.unregisterSpenEventListener(TYPE_BUTTON, buttonListener) } catch (_: Exception) {}
        }
        buttonRegistered = false
        if (bound) {
            try { appContext?.unbindService(conn) } catch (_: Exception) {}
        }
        bound = false
        service = null
        setState(false, "Σε παύση")
    }

    private fun setState(ok: Boolean, msg: String) {
        connected = ok
        lastMessage = msg
        main.post { callback?.onState(ok, msg); StatusBus.notifyChanged() }
    }
}

/** Tiny observer so the activity can refresh its status text. */
object StatusBus {
    private val listeners = mutableSetOf<() -> Unit>()
    fun add(l: () -> Unit) { listeners.add(l) }
    fun remove(l: () -> Unit) { listeners.remove(l) }
    fun notifyChanged() { listeners.toList().forEach { it() } }
}
