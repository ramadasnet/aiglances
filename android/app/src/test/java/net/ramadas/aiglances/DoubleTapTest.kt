package net.ramadas.aiglances

import android.content.Intent
import android.view.ViewConfiguration
import kotlinx.coroutines.runBlocking
import net.ramadas.aiglances.data.Account
import net.ramadas.aiglances.data.AppState
import net.ramadas.aiglances.data.ProviderId
import net.ramadas.aiglances.data.WidgetKind
import net.ramadas.aiglances.widget.DoubleTaps
import net.ramadas.aiglances.widget.ProviderContent
import net.ramadas.aiglances.widget.Status
import net.ramadas.aiglances.widget.TapReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, sdk = [36])
class DoubleTapTest {
    private val app = RuntimeEnvironment.getApplication() as App
    private val taps = DoubleTaps()
    private val done = mutableListOf<String>()
    private var slow = false
    private val timeout = ViewConfiguration.getDoubleTapTimeout().toLong()

    private fun tap(id: Int, target: String = "app") = taps.tap(id, onDouble = { done += "refresh $id"; if (!slow) taps.finished(id) }) { done += "open $id $target" }
    private fun idle(millis: Long) = ShadowLooper.idleMainLooper(millis, TimeUnit.MILLISECONDS)

    @Test
    fun `one tap opens after the system's double-tap time, two refresh`() {
        tap(1)
        idle(timeout - 1)
        assertEquals(emptyList<String>(), done)
        idle(1)
        assertEquals(listOf("open 1 app"), done)
        // On different rows, too.
        tap(1, "Claude")
        idle(timeout - 50)
        tap(1, "Devin")
        idle(5 * timeout)
        assertEquals(listOf("open 1 app", "refresh 1"), done)
    }

    @Test
    fun `slow taps are single ones, and a third or fourth tap adds nothing`() {
        tap(1)
        idle(timeout + 1)
        tap(1)
        idle(timeout + 1)
        assertEquals(listOf("open 1 app", "open 1 app"), done)
        done.clear()
        repeat(4) {
            tap(1)
            idle(150)
        }
        idle(5 * timeout)
        assertEquals(listOf("refresh 1"), done)
        tap(1)
        idle(timeout)
        assertEquals(listOf("refresh 1", "open 1 app"), done)
    }

    @Test
    fun `a tap that Android held back during the refresh adds nothing`() {
        slow = true
        tap(1)
        tap(1)
        idle(8_000)
        tap(1)
        taps.finished(1)
        tap(1)
        idle(timeout)
        assertEquals(listOf("refresh 1"), done)
        tap(1)
        idle(timeout)
        assertEquals(listOf("refresh 1", "open 1 app"), done)
    }

    @Test
    fun `taps on two widgets are not a double tap, and the last one opens`() {
        tap(1)
        idle(100)
        tap(2)
        idle(5 * timeout)
        assertEquals(listOf("open 2 app"), done)
        // A double tap on one doesn't swallow a tap or a double tap on the other.
        tap(1)
        tap(1)
        tap(2)
        idle(5 * timeout)
        assertEquals(listOf("open 2 app", "refresh 1", "open 2 app"), done)
        done.clear()
        tap(1)
        idle(100)
        tap(1)
        idle(50)
        tap(2)
        idle(50)
        tap(2)
        idle(5 * timeout)
        assertEquals(listOf("refresh 1", "refresh 2"), done)
    }

    @Test
    fun `only widgets without the button wait, and both open the same`() = runBlocking<Unit> {
        val state = AppState(accounts = mapOf(ProviderId.DEVIN to Account(connectedAt = 1)))
        val content = listOf(ProviderContent(ProviderId.DEVIN, Status.OK), ProviderContent(ProviderId.CLAUDE, Status.OK))
        val direct = app.updater.actions(42, WidgetKind.LIST, content, state)
        val waiting = app.updater.actions(42, WidgetKind.LIST, content, state, doubleTap = true)
        for ((now, later) in listOf(direct.open to waiting.open, direct.openProvider(ProviderId.CLAUDE) to waiting.openProvider(ProviderId.CLAUDE))) {
            assertTrue(now.isActivity && later.isBroadcast)
            TapReceiver().onReceive(app, shadowOf(later).savedIntent)
            assertNull(shadowOf(app).nextStartedActivity)
            idle(timeout)
            val opened = shadowOf(app).nextStartedActivity
            val expected = shadowOf(now).savedIntent
            assertEquals(expected.component, opened.component)
            assertEquals(expected.dataString, opened.dataString)
            assertTrue(opened.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        }
        // Each row and the background have an intent of their own.
        val intents = listOf(waiting.open, waiting.openProvider(ProviderId.CLAUDE), waiting.openProvider(ProviderId.DEVIN))
        assertEquals(3, intents.map { shadowOf(it).savedIntent.data }.distinct().size)
        assertEquals(3, intents.distinct().size)
    }
}
