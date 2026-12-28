package net.ramadas.aiglances

import android.appwidget.AppWidgetManager
import android.util.SizeF
import android.widget.FrameLayout
import android.widget.LinearLayout
import net.ramadas.aiglances.data.Account
import net.ramadas.aiglances.data.AppState
import net.ramadas.aiglances.data.ListStyle
import net.ramadas.aiglances.data.ProviderId
import net.ramadas.aiglances.data.WidgetConfig
import net.ramadas.aiglances.data.WidgetKind
import net.ramadas.aiglances.ui.MainActivity
import net.ramadas.aiglances.ui.WidgetEditorActivity
import net.ramadas.aiglances.widget.ProviderContent
import net.ramadas.aiglances.widget.Status
import net.ramadas.aiglances.widget.WidgetRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, sdk = [36])
class WidgetTapTest {
    private val app = RuntimeEnvironment.getApplication() as App
    private val state = AppState(accounts = mapOf(ProviderId.DEVIN to Account(connectedAt = 1, fromServer = true)))

    @Test
    fun `single provider widgets open their provider even when sign-in is needed`() {
        for (kind in listOf(WidgetKind.SQUARE, WidgetKind.BAR)) {
            for (status in listOf(Status.OK, Status.SIGN_IN)) {
                val actions = app.updater.actions(42, kind, listOf(ProviderContent(ProviderId.DEVIN, status)), state)
                val intent = shadowOf(actions.open).savedIntent
                assertEquals(MainActivity::class.java.name, intent.component?.className)
                assertEquals("aiglances://provider/DEVIN", intent.dataString)
            }
        }
    }

    @Test
    fun `each list row opens its provider in every style`() {
        val content = listOf(ProviderContent(ProviderId.DEVIN, Status.SIGN_IN), ProviderContent(ProviderId.CLAUDE, Status.OK))
        val actions = app.updater.actions(42, WidgetKind.LIST, content, state)
        for (style in ListStyle.entries) {
            val config = WidgetConfig(WidgetKind.LIST, listStyle = style)
            val views = WidgetRenderer(app).render(config, content, SizeF(330f, 200f), actions = actions)
            val widget = views.apply(app, FrameLayout(app))
            val list = widget.findViewById<LinearLayout>(R.id.rows)
            // Rings are side by side in a row of their own.
            val rows = if (style == ListStyle.RINGS) list.getChildAt(0) as LinearLayout else list

            assertEquals(2, rows.childCount)
            assertTrue(rows.getChildAt(0).performClick())
            assertEquals("aiglances://provider/DEVIN", shadowOf(app).nextStartedActivity.dataString)
            assertTrue(rows.getChildAt(1).performClick())
            assertEquals("aiglances://provider/CLAUDE", shadowOf(app).nextStartedActivity.dataString)
            assertTrue(widget.performClick())
            assertEquals("aiglances://server", shadowOf(app).nextStartedActivity.dataString)
        }
    }

    @Test
    fun `empty widgets open their editor`() {
        for (kind in WidgetKind.entries) {
            val actions = app.updater.actions(42, kind, emptyList(), state)
            val intent = shadowOf(actions.open).savedIntent
            assertEquals(WidgetEditorActivity::class.java.name, intent.component?.className)
            assertEquals(42, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1))
        }
    }
}
