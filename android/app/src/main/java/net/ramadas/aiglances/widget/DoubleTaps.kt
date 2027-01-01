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

    /** [onDouble] has to end with a call to [finished]. */
    fun tap(id: Int, onDouble: () -> Unit, onSingle: () -> Unit) {
        val now = SystemClock.uptimeMillis()
        // More taps during or right after a double one belong to it.
        if (id == widget && now < quietUntil) {
            quietUntil = maxOf(quietUntil, now + timeout)
            return
        }
        // A tap on another widget replaces one that still waits: only one of them can open.
        val isSecond = single != null && id == widget
        single?.let(handler::removeCallbacks)
        single = null
        widget = id
        if (isSecond) {
            quietUntil = now + LONGEST + timeout
            onDouble()
        } else {
            quietUntil = 0L
            single = Runnable {
                single = null
                onSingle()
            }.also { handler.postDelayed(it, timeout) }
        }
    }

    /** What the double tap on [id] started is done. Android delivers taps from that time only now. */
    fun finished(id: Int) {
        if (id == widget) quietUntil = SystemClock.uptimeMillis() + timeout
    }

    private companion object {
        /** Longer than a receiver may hold taps back. */
        const val LONGEST = 10_000L
    }
}
