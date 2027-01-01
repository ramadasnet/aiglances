package net.ramadas.aiglances.widget

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ViewConfiguration

/**
 * Tells a double tap on a widget from a single one, which has to wait that long to be sure. Widgets only report single taps.
 * Call it on the main thread.
 */
class DoubleTaps {
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = ViewConfiguration.getDoubleTapTimeout().toLong()

    /** The widget of the last tap, and what that tap does when it stays alone. */
    private var widget = 0
    private var single: Runnable? = null
    private var quietUntil = 0L

    fun tap(id: Int, onDouble: () -> Unit, onSingle: () -> Unit) {
        val now = SystemClock.uptimeMillis()
        // More taps right after a double one belong to it.
        if (id == widget && now < quietUntil) {
            quietUntil = now + timeout
            return
        }
        // A tap on another widget replaces one that still waits: only one of them can open.
        val isSecond = single != null && id == widget
        single?.let(handler::removeCallbacks)
        single = null
        widget = id
        if (isSecond) {
            quietUntil = now + timeout
            onDouble()
        } else {
            quietUntil = 0L
            single = Runnable {
                single = null
                onSingle()
            }.also { handler.postDelayed(it, timeout) }
        }
    }
}
