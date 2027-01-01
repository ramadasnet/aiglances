package net.ramadas.aiglances

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Animatable
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.ramadas.aiglances.data.Account
import net.ramadas.aiglances.data.Amount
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

/** The refresh button, what moves without it, and that it ends. */
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, sdk = [36])
class WidgetRefreshingTest {
    private val app = RuntimeEnvironment.getApplication() as App
    private val manager = AppWidgetManager.getInstance(app)
    private val content = listOf(ProviderContent(ProviderId.ZAI, Status.OK, listOf(Meter(UsageWindow.WEEKLY, 40.0)), 1))

    private fun View.shows(id: Int) = findViewById<View>(id).let { view ->
        generateSequence(view) { it.parent as? View }.all { it.visibility == View.VISIBLE }
    }

    private fun View.all(wanted: Int): List<View> = when {
        id == wanted -> listOf(this)
        this is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).all(wanted) }
        else -> emptyList()
    }

    private fun render(config: WidgetConfig, items: List<ProviderContent>, size: SizeF, refreshing: Boolean = true): View =
        WidgetRenderer(app).render(config, items, size, refreshing).apply(app, FrameLayout(app))

    @Test
    fun `a button turns, and without it the rings, the bars or a small icon move`() {
        val sizes = mapOf(
            WidgetKind.SQUARE to listOf(SizeF(170f, 180f), SizeF(100f, 100f)),
            WidgetKind.BAR to listOf(SizeF(330f, 72f), SizeF(330f, 160f)),
            WidgetKind.LIST to listOf(SizeF(330f, 200f), SizeF(330f, 72f)),
        )
        for ((kind, all) in sizes) for (size in all) for (style in ListStyle.entries) for (showRefresh in listOf(true, false)) for (refreshing in listOf(true, false)) {
            val config = WidgetConfig(kind, listOf(ProviderId.ZAI), listStyle = style, showRefresh = showRefresh)
            val widget = render(config, content, size, refreshing)
            val hasButton = showRefresh && size.width > 100
            val loading = refreshing && !hasButton
            val name = "$kind $size $style button=$showRefresh refreshing=$refreshing"
            assertEquals(name, hasButton, widget.shows(R.id.refresh))
            assertEquals(name, hasButton && refreshing, widget.shows(R.id.refresh_spinner))
            assertEquals(name, loading && kind == WidgetKind.SQUARE, widget.shows(R.id.refreshing))
            assertEquals(name, if (loading && config.showsRings) 1 else 0, widget.all(R.id.ring_outer_loading).size)
            assertEquals(name, if (loading && kind != WidgetKind.SQUARE && !config.showsRings) 1 else 0, widget.all(R.id.bar_loading).size)
            // The launcher animates them, which needs no process of ours to end it.
            for (id in listOf(R.id.refresh_spinner, R.id.refreshing, R.id.ring_outer_loading, R.id.ring_inner_loading, R.id.bar_tile)) {
                for (view in widget.all(id)) assertTrue(name, (view as ProgressBar).indeterminateDrawable is Animatable)
            }
        }
    }

    private val twoLimits = ProviderContent(ProviderId.CLAUDE, Status.OK, listOf(Meter(UsageWindow.FIVE_HOUR, 30.0), Meter(UsageWindow.WEEKLY, 70.0)), 1)
    private val amount = ProviderContent(ProviderId.DEEPSEEK, Status.OK, listOf(Meter(UsageWindow.BALANCE, amount = Amount(12.4, "USD"))), 1)
    private val items = listOf(twoLimits, content.single(), amount, ProviderContent(ProviderId.GROK, Status.NOT_CONNECTED))

    private fun list(style: ListStyle) = WidgetConfig(WidgetKind.LIST, items.map { it.provider }, listStyle = style, showRefresh = false)

    @Test
    fun `each ring of a provider moves in place of what is used`() {
        fun cells(refreshing: Boolean) = render(list(ListStyle.RINGS), items, SizeF(330f, 200f), refreshing).all(R.id.row)
        fun View.used() = listOf(R.id.ring_outer, R.id.ring_inner).count { findViewById<ImageView>(it).drawable != null }
        fun View.moving() = listOf(R.id.ring_outer_loading, R.id.ring_inner_loading).count { findViewById<View>(it) != null && shows(it) }
        // An amount gets a ring only for that time, and what isn't connected isn't asked for.
        assertEquals(listOf(2, 1, 1, 0), cells(refreshing = true).map { it.moving() })
        assertEquals(listOf(0, 0, 0, 0), cells(refreshing = true).map { it.used() })
        assertEquals(listOf(0, 0, 0, 0), cells(refreshing = false).map { it.moving() })
        assertEquals(listOf(2, 1, 0, 0), cells(refreshing = false).map { it.used() })
    }

    @Test
    fun `bars move in place of what is used`() {
        fun rows(style: ListStyle) = render(list(style), items, SizeF(330f, 220f)).all(R.id.row)
        fun View.progress() = findViewById<ProgressBar>(R.id.row_bar).progress
        // A default row with an amount has no room for a bar, and a compact one does.
        assertEquals(listOf(1, 1, 0, 0), rows(ListStyle.DEFAULT).map { it.all(R.id.bar_loading).size })
        assertEquals(listOf(1, 1, 1, 0), rows(ListStyle.COMPACT).map { it.all(R.id.bar_loading).size })
        for (style in listOf(ListStyle.DEFAULT, ListStyle.COMPACT)) assertEquals(listOf(0, 0), rows(style).take(2).map { it.progress() })
        // A header with both limits.
        val bar = render(WidgetConfig(WidgetKind.BAR, listOf(ProviderId.CLAUDE), showRefresh = false), listOf(twoLimits), SizeF(330f, 160f))
        assertEquals(2, bar.all(R.id.bar_loading).size)
        // One tile is wide enough for a phone.
        assertEquals(1, rows(ListStyle.DEFAULT).first().all(R.id.bar_tile).size)
        assertEquals(3, render(list(ListStyle.DEFAULT), items, SizeF(900f, 220f)).all(R.id.row).first().all(R.id.bar_tile).size)
    }

    @Test
    fun `a small icon shows where nothing else can move`() {
        fun icon(kind: WidgetKind, style: ListStyle) =
            render(WidgetConfig(kind, listOf(amount.provider), listStyle = style, showRefresh = false), listOf(amount), SizeF(330f, 200f)).shows(R.id.refreshing)
        assertTrue(icon(WidgetKind.SQUARE, ListStyle.DEFAULT))
        assertTrue(icon(WidgetKind.BAR, ListStyle.DEFAULT))
        assertTrue(icon(WidgetKind.LIST, ListStyle.DEFAULT))
        assertEquals(false, icon(WidgetKind.LIST, ListStyle.COMPACT))
        assertEquals(false, icon(WidgetKind.LIST, ListStyle.RINGS))
    }

    private fun place(showRefresh: Boolean, style: ListStyle = ListStyle.DEFAULT): Int = runBlocking {
        val id = 7
        val name = ComponentName(app, ListWidget::class.java)
        shadowOf(manager).addInstalledProvider(AppWidgetProviderInfo().apply { provider = name })
        shadowOf(manager).setAllowedToBindAppWidgets(true)
        assertTrue(manager.bindAppWidgetIdIfAllowed(id, name))
        app.store.updateData {
            AppState(
                accounts = mapOf(ProviderId.ZAI to Account(connectedAt = 1)),
                usage = mapOf(ProviderId.ZAI to UsageRecord(UsageReport(content.single().meters), fetchedAt = 1, attemptedAt = 1)),
                widgets = mapOf(id to WidgetConfig(WidgetKind.LIST, listOf(ProviderId.ZAI), listStyle = style, showRefresh = showRefresh)),
            )
        }
        id
    }

    private fun drawn(id: Int): View = shadowOf(manager).getViewFor(id)

    /** There is no key here, so the refresh fails. */
    @Test
    fun `a refresh from the app shows on the widget and ends, also when it fails`() = runBlocking {
        for ((style, moving) in listOf(ListStyle.DEFAULT to R.id.bar_loading, ListStyle.RINGS to R.id.ring_outer_loading)) {
            val id = place(showRefresh = false, style)
            app.updater.update(app.store.data.first(), listOf(id), refreshing = true)
            assertEquals(1, drawn(id).all(moving).size)
            app.refreshAll(force = true)
            assertEquals(0, drawn(id).all(moving).size)
        }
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
