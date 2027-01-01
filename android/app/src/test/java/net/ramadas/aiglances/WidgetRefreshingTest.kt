package net.ramadas.aiglances

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Animatable
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.ramadas.aiglances.data.Account
import net.ramadas.aiglances.data.AppState
import net.ramadas.aiglances.data.ListStyle
import net.ramadas.aiglances.data.Meter
import net.ramadas.aiglances.data.ProviderId
import net.ramadas.aiglances.data.UsageRecord
import net.ramadas.aiglances.data.UsageReport
import net.ramadas.aiglances.data.UsageWindow
import net.ramadas.aiglances.data.WidgetConfig
import net.ramadas.aiglances.data.WidgetKind
import net.ramadas.aiglances.widget.ListWidget
import net.ramadas.aiglances.widget.ProviderContent
import net.ramadas.aiglances.widget.RefreshReceiver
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

/** The refresh button, what shows in its place, and that it ends. */
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, sdk = [36])
class WidgetRefreshingTest {
    private val app = RuntimeEnvironment.getApplication() as App
    private val manager = AppWidgetManager.getInstance(app)
    private val content = listOf(ProviderContent(ProviderId.ZAI, Status.OK, listOf(Meter(UsageWindow.WEEKLY, 40.0)), 1))

    private fun View.shows(id: Int) = findViewById<View>(id).let { view ->
        generateSequence(view) { it.parent as? View }.all { it.visibility == View.VISIBLE }
    }

    @Test
    fun `the button can be hidden in every widget, and the icon shows only while it is refreshed`() {
        val sizes = mapOf(
            WidgetKind.SQUARE to listOf(SizeF(170f, 180f), SizeF(100f, 100f)),
            WidgetKind.BAR to listOf(SizeF(330f, 72f), SizeF(330f, 160f)),
            WidgetKind.LIST to listOf(SizeF(330f, 200f), SizeF(330f, 72f)),
        )
        for ((kind, all) in sizes) for (size in all) for (style in ListStyle.entries) for (showRefresh in listOf(true, false)) for (refreshing in listOf(true, false)) {
            val config = WidgetConfig(kind, listOf(ProviderId.ZAI), listStyle = style, showRefresh = showRefresh)
            val widget = WidgetRenderer(app).render(config, content, size, refreshing).apply(app, FrameLayout(app))
            val hasButton = showRefresh && size.width > 100
            val name = "$kind $size $style button=$showRefresh refreshing=$refreshing"
            assertEquals(name, hasButton, widget.shows(R.id.refresh))
            assertEquals(name, hasButton && refreshing, widget.shows(R.id.refresh_spinner))
            assertEquals(name, !hasButton && refreshing, widget.shows(R.id.refreshing))
            // It is animated by the launcher, which needs no process of ours to end it.
            for (id in listOf(R.id.refresh_spinner, R.id.refreshing)) assertTrue(widget.findViewById<ProgressBar>(id).indeterminateDrawable is Animatable)
        }
    }

    private fun place(showRefresh: Boolean): Int = runBlocking {
        val id = 7
        val name = ComponentName(app, ListWidget::class.java)
        shadowOf(manager).addInstalledProvider(AppWidgetProviderInfo().apply { provider = name })
        shadowOf(manager).setAllowedToBindAppWidgets(true)
        assertTrue(manager.bindAppWidgetIdIfAllowed(id, name))
        app.store.updateData {
            AppState(
                accounts = mapOf(ProviderId.ZAI to Account(connectedAt = 1)),
                usage = mapOf(ProviderId.ZAI to UsageRecord(UsageReport(content.single().meters), fetchedAt = 1, attemptedAt = 1)),
                widgets = mapOf(id to WidgetConfig(WidgetKind.LIST, listOf(ProviderId.ZAI), showRefresh = showRefresh)),
            )
        }
        id
    }

    private fun drawn(id: Int): View = shadowOf(manager).getViewFor(id)

    /** There is no key here, so the refresh fails. */
    @Test
    fun `a refresh from the app shows on the widget and ends, also when it fails`() = runBlocking {
        val id = place(showRefresh = false)
        val state = app.store.data.first()
        app.updater.update(state, listOf(id), refreshing = true)
        assertTrue(drawn(id).shows(R.id.refreshing))
        app.refreshAll(force = true)
        assertEquals(false, drawn(id).shows(R.id.refreshing))
    }

    @Test
    fun `a tap on the button ends as well`() = runBlocking {
        val id = place(showRefresh = true)
        app.updater.update(app.store.data.first(), listOf(id), refreshing = true)
        assertTrue(drawn(id).shows(R.id.refresh_spinner))
        RefreshReceiver().onReceive(app, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        withTimeout(8_000) { while (app.store.data.first().usage.getValue(ProviderId.ZAI).error == null) delay(20) }
        withTimeout(2_000) { while (drawn(id).shows(R.id.refresh_spinner)) delay(20) }
    }

    @Test
    fun `a deleted widget leaves the list and isn't polled anymore`() = runBlocking {
        val id = place(showRefresh = true)
        app.jobs.update(app.store.data.first())
        app.deleteWidget(id)
        assertEquals(emptyMap<Int, WidgetConfig>(), app.store.data.first().widgets)
        assertEquals(0, app.getSystemService(android.app.job.JobScheduler::class.java).allPendingJobs.size)
    }
}
